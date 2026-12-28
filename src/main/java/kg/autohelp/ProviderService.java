package kg.autohelp;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProviderService {
    private static final ZoneOffset UTC = ZoneOffset.UTC;

    private final JdbcClient db;
    private final long locationMaxAgeSeconds;

    ProviderService(JdbcClient db,
                    @Value("${app.location-max-age-seconds:300}") long locationMaxAgeSeconds) {
        this.db = db;
        this.locationMaxAgeSeconds = Math.max(1, locationMaxAgeSeconds);
    }

    @Transactional
    public Dto.Provider save(String id, Dto.ProviderProfile p) {
        int changed = db.sql("update providers set name=?, phone=?, tow=?, van=? where id=?")
                .params(p.name(), p.phone(), p.tow(), p.van(), id).update();
        if (changed == 0) {
            db.sql("insert into providers(name, phone, tow, van, id) values (?,?,?,?,?)")
                    .params(p.name(), p.phone(), p.tow(), p.van(), id).update();
        }
        return get(id);
    }

    public void move(String id, Dto.Location l) {
        if (l == null || l.lat() == null || l.lng() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location is required");
        }
        double lat = l.lat();
        double lng = l.lng();
        validateCoords(lat, lng);
        OffsetDateTime now = OffsetDateTime.now(UTC);
        int changed = db.sql("update providers set lat=?, lng=?, location_updated_at=? where id=?")
                .params(lat, lng, now, id).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Fill in the provider profile first");
        }
    }

    public List<Dto.NearbyProvider> findNearby(double lat, double lng, double radiusKm, boolean onlyFresh) {
        validateCoords(lat, lng);
        double maxKm = (!Double.isFinite(radiusKm) || radiusKm <= 0) ? 15.0 : Math.min(radiusKm, 200.0);
        OffsetDateTime now = OffsetDateTime.now(UTC);
        OffsetDateTime cutoff = now.minusSeconds(locationMaxAgeSeconds);

        return db.sql("""
                select p.*,
                  (select avg(cast(o.rating as double precision)) from orders o where o.provider_id = p.id) as avg_rating,
                  (select count(*) from orders o where o.provider_id = p.id and o.status = 'completed') as done
                from providers p
                where p.lat is not null and p.lng is not null
                """)
                .query((rs, n) -> {
                    double pLat = rs.getDouble("lat");
                    double pLng = rs.getDouble("lng");
                    double dist = haversineKm(lat, lng, pLat, pLng);

                    OffsetDateTime updatedAt = rs.getObject("location_updated_at", OffsetDateTime.class);
                    long ageSec = updatedAt == null
                            ? Long.MAX_VALUE
                            : Math.max(0L, Duration.between(updatedAt.toInstant(), now.toInstant()).getSeconds());
                    boolean fresh = updatedAt != null && updatedAt.isAfter(cutoff);

                    Dto.Provider provider = new Dto.Provider(
                            rs.getString("id"),
                            rs.getString("name"),
                            rs.getString("phone"),
                            rs.getString("tow"),
                            rs.getString("van"),
                            pLat,
                            pLng,
                            rs.getObject("avg_rating", Double.class),
                            rs.getLong("done"),
                            updatedAt,
                            fresh
                    );
                    return new Dto.NearbyProvider(provider, Math.round(dist * 100.0) / 100.0, ageSec);
                })
                .list()
                .stream()
                .filter(item -> !onlyFresh || item.provider().locationFresh())
                .filter(item -> item.distanceKm() <= maxKm)
                .sorted(Comparator.comparingDouble(Dto.NearbyProvider::distanceKm))
                .toList();
    }

    public Optional<Dto.Provider> find(String id) {
        OffsetDateTime cutoff = OffsetDateTime.now(UTC).minusSeconds(locationMaxAgeSeconds);
        return db.sql("""
                select p.*,
                  (select avg(cast(o.rating as double precision)) from orders o where o.provider_id = p.id) as avg_rating,
                  (select count(*) from orders o where o.provider_id = p.id and o.status = 'completed') as done
                from providers p where p.id = ?""")
                .param(id)
                .query((rs, n) -> {
                    OffsetDateTime updatedAt = rs.getObject("location_updated_at", OffsetDateTime.class);
                    boolean fresh = updatedAt != null && updatedAt.isAfter(cutoff);
                    return new Dto.Provider(
                            rs.getString("id"),
                            rs.getString("name"),
                            rs.getString("phone"),
                            rs.getString("tow"),
                            rs.getString("van"),
                            rs.getObject("lat", Double.class),
                            rs.getObject("lng", Double.class),
                            rs.getObject("avg_rating", Double.class),
                            rs.getLong("done"),
                            updatedAt,
                            fresh
                    );
                })
                .optional();
    }

    public Dto.Provider get(String id) {
        return find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider not found"));
    }

    public String verificationStatus(String id) {
        return db.sql("select verification_status from providers where id = ?")
                .param(id)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider not found"));
    }

    public boolean isApproved(String id) {
        return "approved".equalsIgnoreCase(verificationStatus(id));
    }

    @Transactional
    public void setVerificationStatus(String id, String status) {
        String normalized = status == null ? "" : status.trim().toLowerCase();
        if (!List.of("pending", "approved", "rejected").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification status");
        }
        int changed = db.sql("update providers set verification_status = ? where id = ?")
                .params(normalized, id)
                .update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Provider not found");
        }
    }

    private static void validateCoords(double lat, double lng) {
        if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0
                || !Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid coordinates");
        }
    }

    private static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        final double earthRadiusKm = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * earthRadiusKm * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
