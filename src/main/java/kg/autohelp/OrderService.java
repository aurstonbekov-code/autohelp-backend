package kg.autohelp;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrderService {
    /** The signed-in person, taken from the token. */
    public record User(String id, String role) {
        boolean isProvider() { return role.equals("provider"); }
    }

    private final JdbcClient db;
    private final ProviderService providers;
    private final Prices prices;
    private final int revenuePercent;
    private final int ourPercent;

    OrderService(JdbcClient db, ProviderService providers, Prices prices,
                 @Value("${app.revenue-percent:10}") int revenuePercent,
                 @Value("${app.our-percent:70}") int ourPercent) {
        Money.split(0, revenuePercent, ourPercent); // refuse to start with wrong percents
        this.db = db;
        this.providers = providers;
        this.prices = prices;
        this.revenuePercent = revenuePercent;
        this.ourPercent = ourPercent;
    }

    @Transactional
    public Dto.Order create(User user, Dto.Draft d) {
        String id = UUID.randomUUID().toString();
        Dto.Place to = d.destination();
        db.sql("""
                insert into orders(id, customer_id, service, description, photo, price, urgent, status, created_at,
                  pickup_id, pickup_name, pickup_address, pickup_lat, pickup_lng,
                  dest_id, dest_name, dest_address, dest_lat, dest_lng)
                values (?,?,?,?,?,?,?,'searching',?, ?,?,?,?,?, ?,?,?,?,?)""")
                .params(id, user.id(), d.service(), d.description(), d.photo(), prices.of(d.service()), Boolean.TRUE.equals(d.urgent()), now(),
                        d.pickup().id(), d.pickup().name(), d.pickup().address(), d.pickup().lat(), d.pickup().lng(),
                        to == null ? null : to.id(), to == null ? null : to.name(), to == null ? null : to.address(),
                        to == null ? null : to.lat(), to == null ? null : to.lng())
                .update();
        return get(user, id);
    }

    public Dto.Order get(User user, String id) {
        Row row = row(id, false);
        boolean mine = user.id().equals(user.isProvider() ? row.order.providerId() : row.customerId);
        boolean open = user.isProvider() && row.order.status() == OrderStatus.searching;
        if (!mine && !open) throw notFound();
        return view(user, row.order);
    }

    /** Customer: own history. Provider: open requests plus own jobs. */
    public List<Dto.Order> list(User user) {
        String where = user.isProvider() ? "status = 'searching' or provider_id = ?" : "customer_id = ?";
        return db.sql("select id from orders where " + where + " order by created_at desc limit 50")
                .param(user.id()).query(String.class).list()
                .stream().map(id -> get(user, id)).toList();
    }

    @Transactional
    public void offer(User user, String orderId, Dto.NewOffer o) {
        require(o.eta() >= 1 && o.eta() <= 600, "Invalid eta");
        require(Double.isFinite(o.distance()) && o.distance() >= 0, "Invalid distance");
        providers.get(user.id());
        if (!providers.isApproved(user.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Provider is not verified");
        }
        Dto.Order order = row(orderId, true).order;
        require(order.status() == OrderStatus.searching, "Order is no longer open");
        int changed = db.sql("update offers set price=?, eta=?, distance=? where order_id=? and provider_id=?")
                .params(order.price(), o.eta(), o.distance(), orderId, user.id()).update();
        if (changed == 0) {
            db.sql("insert into offers(price, eta, distance, order_id, provider_id) values (?,?,?,?,?)")
                    .params(order.price(), o.eta(), o.distance(), orderId, user.id()).update();
        }
    }

    @Transactional
    public Dto.Order accept(User user, String orderId, Dto.Accept a) {
        Row row = row(orderId, true);
        if (!row.customerId.equals(user.id())) throw notFound();
        require(row.order.status().canBecome(OrderStatus.accepted), "Order is no longer open");
        boolean same = offers(orderId).stream()
                .anyMatch(o -> o.providerId().equals(a.providerId()) && o.price() == a.price());
        require(same, "The offer has changed, please refresh");
        if (!providers.isApproved(a.providerId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Provider is not verified");
        }
        db.sql("update orders set status='accepted', provider_id=?, agreed=? where id=?")
                .params(a.providerId(), a.price(), orderId).update();
        return get(user, orderId);
    }

    @Transactional
    public Dto.Order changeStatus(User user, String orderId, OrderStatus next) {
        Row row = row(orderId, true); // locks the order: two clicks cannot run at once
        boolean customer = !user.isProvider() && user.id().equals(row.customerId);
        boolean provider = user.isProvider() && user.id().equals(row.order.providerId());
        if (!customer && !provider) throw notFound();
        if (!provider && next != OrderStatus.cancelled)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the provider moves the order forward");
        if (row.order.status() == next) return view(user, row.order); // repeated click: nothing happens
        require(row.order.status().canBecome(next), "Cannot go from " + row.order.status() + " to " + next);
        db.sql("update orders set status=? where id=?").params(next.name(), orderId).update();
        if (next == OrderStatus.completed) settle(row.order);
        return get(user, orderId);
    }

    /** Writes the money line once, in the same transaction as the "completed" status. */
    private void settle(Dto.Order o) {
        require(o.providerId() != null && !o.providerId().isBlank(), "Missing provider");
        require(o.agreed() != null && o.agreed() > 0, "Missing agreed price");
        Money.Split s = Money.split(o.agreed(), revenuePercent, ourPercent);
        db.sql("""
                insert into settlements(order_id, provider_id, price, revenue_percent, our_percent,
                  revenue_tyiyn, our_tyiyn, partner_tyiyn, completed_at) values (?,?,?,?,?,?,?,?,?)""")
                .params(o.id(), o.providerId(), o.agreed(), revenuePercent, ourPercent,
                        s.revenue(), s.ours(), s.partner(), now())
                .update();
    }

    @Transactional
    public void rate(User user, String orderId, int rating) {
        require(rating >= 1 && rating <= 5, "Rating must be between 1 and 5");
        int changed = db.sql("update orders set rating=? where id=? and customer_id=? and status='completed' and rating is null")
                .params(rating, orderId, user.id()).update();
        require(changed == 1, "Only your completed order can be rated, and only once");
    }

    public List<Dto.Message> messages(User user, String orderId, String providerId, long after) {
        checkChat(user, orderId, providerId);
        return db.sql("select * from messages where order_id=? and provider_id=? and id>? order by id limit 200")
                .params(orderId, providerId, after)
                .query((rs, n) -> new Dto.Message(rs.getLong("id"),
                        rs.getString("sender_id").equals(user.id()) ? "me" : "them",
                        rs.getString("body"), rs.getObject("created_at", OffsetDateTime.class)))
                .list();
    }

    @Transactional
    public Dto.Message send(User user, String orderId, String providerId, String text) {
        checkChat(user, orderId, providerId);
        OffsetDateTime date = now();
        var key = new GeneratedKeyHolder();
        db.sql("insert into messages(order_id, provider_id, sender_id, body, created_at) values (?,?,?,?,?)")
                .params(orderId, providerId, user.id(), text, date)
                .update(key, "id");
        Number id = key.getKey();
        require(id != null, "Failed to save message");
        return new Dto.Message(id.longValue(), "me", text, date);
    }

    /** A chat is between the customer and one provider. */
    private void checkChat(User user, String orderId, String providerId) {
        Row row = row(orderId, false);
        if (user.isProvider()) {
            boolean allowed = user.id().equals(providerId)
                    && (row.order.status() == OrderStatus.searching || providerId.equals(row.order.providerId()));
            if (!allowed) throw notFound();
        } else {
            if (!user.id().equals(row.customerId)) throw notFound();
            boolean known = offers(orderId).stream().anyMatch(o -> o.providerId().equals(providerId));
            if (!known) throw notFound();
        }
    }

    public Dto.Report report(OffsetDateTime from, OffsetDateTime to) {
        List<Dto.Settlement> items = db.sql(
                        "select * from settlements where completed_at >= ? and completed_at < ? order by completed_at")
                .params(from, to)
                .query((rs, n) -> new Dto.Settlement(rs.getString("order_id"), rs.getString("provider_id"),
                        rs.getLong("price"), rs.getInt("revenue_percent"), rs.getInt("our_percent"),
                        som(rs.getLong("revenue_tyiyn")), som(rs.getLong("our_tyiyn")),
                        som(rs.getLong("partner_tyiyn")), rs.getObject("completed_at", OffsetDateTime.class)))
                .list();
        return new Dto.Report(items.size(),
                items.stream().map(Dto.Settlement::revenue).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(Dto.Settlement::ours).reduce(BigDecimal.ZERO, BigDecimal::add),
                items.stream().map(Dto.Settlement::partner).reduce(BigDecimal.ZERO, BigDecimal::add),
                items);
    }

    private static BigDecimal som(long tyiyn) { return BigDecimal.valueOf(tyiyn, 2); }

    private static OffsetDateTime now() { return OffsetDateTime.now(ZoneOffset.UTC); }

    private static void require(boolean ok, String message) {
        if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
    }

    private record Row(String customerId, Dto.Order order) {}

    private Row row(String id, boolean lock) {
        return db.sql("select * from orders where id = ?" + (lock ? " for update" : ""))
                .param(id).query((rs, n) -> map(rs)).optional().orElseThrow(OrderService::notFound);
    }

    private static Row map(ResultSet rs) throws SQLException {
        OrderStatus status = OrderStatus.valueOf(rs.getString("status"));
        return new Row(rs.getString("customer_id"), new Dto.Order(rs.getString("id"), rs.getString("service"),
                place(rs, "pickup"), place(rs, "dest"), rs.getString("description"), rs.getString("photo"),
                rs.getLong("price"), rs.getBoolean("urgent"), status, List.of(), 0,
                rs.getString("provider_id"), rs.getObject("agreed", Long.class),
                status == OrderStatus.completed ? 1 : 0, rs.getObject("rating", Integer.class),
                rs.getObject("created_at", OffsetDateTime.class), null));
    }

    private static Dto.Place place(ResultSet rs, String p) throws SQLException {
        if (rs.getString(p + "_id") == null) return null;
        return new Dto.Place(rs.getString(p + "_id"), rs.getString(p + "_name"), rs.getString(p + "_address"),
                rs.getDouble(p + "_lat"), rs.getDouble(p + "_lng"));
    }

    private List<Dto.Offer> offers(String orderId) {
        return db.sql("select * from offers where order_id = ? order by price")
                .param(orderId)
                .query((rs, n) -> new Dto.Offer(rs.getString("provider_id"), rs.getLong("price"),
                        rs.getInt("eta"), rs.getDouble("distance")))
                .list();
    }

    /** Adds offers and the chosen provider. A provider never sees competitors' offers. */
    private Dto.Order view(User user, Dto.Order o) {
        List<Dto.Offer> offers = offers(o.id()).stream()
                .filter(f -> !user.isProvider() || f.providerId().equals(user.id())).toList();
        Dto.Provider chosen = o.providerId() == null ? null : providers.find(o.providerId()).orElse(null);
        return new Dto.Order(o.id(), o.service(), o.pickup(), o.destination(), o.description(), o.photo(), o.price(),
                o.urgent(), o.status(), offers, o.round(), o.providerId(), o.agreed(), o.progress(), o.rating(),
                o.date(), chosen);
    }
}
