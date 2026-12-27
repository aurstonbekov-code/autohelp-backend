package kg.autohelp;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
        double lat = l.lat();
        double lng = l.lng();
        if (!Double.isFinite(lat) || lat < -90 || lat > 90
                || !Double.isFinite(lng) || lng < -180 || lng > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid coordinates");
        }
        OffsetDateTime now = OffsetDateTime.now(UTC);
        int changed = db.sql("update providers set lat=?, lng=?, location_updated_at=? where id=?")
                .params(lat, lng, now, id).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Fill in the provider profile first");
        }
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
}
