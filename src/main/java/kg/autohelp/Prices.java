package kg.autohelp;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Fixed price of each service, in som. Change them in .env. */
@Component
public class Prices {
    private final Map<String, Long> list;

    Prices(@Value("${app.price.tow}") long tow, @Value("${app.price.battery}") long battery,
           @Value("${app.price.tire}") long tire, @Value("${app.price.fuel}") long fuel,
           @Value("${app.price.mechanic}") long mechanic) {
        list = Map.of("tow", tow, "battery", battery, "tire", tire, "fuel", fuel, "mechanic", mechanic);
        if (list.values().stream().anyMatch(p -> p < 1)) throw new IllegalStateException("Prices must be above zero");
    }

    public Map<String, Long> all() { return list; }

    public long of(String service) { return list.get(service); }
}
