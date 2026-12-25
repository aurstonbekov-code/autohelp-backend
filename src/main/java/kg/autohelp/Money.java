package kg.autohelp;

/** All money math. Amounts are whole tyiyn (1 som = 100 tyiyn), so no fractions get lost. */
public final class Money {
    private Money() {}

    /** revenue = what the service earns from the order; ours + partner = revenue, always. */
    public record Split(long revenue, long ours, long partner) {}

    public static Split split(long priceSom, int revenuePercent, int ourPercent) {
        if (priceSom < 0) throw new IllegalArgumentException("price must not be negative");
        if (revenuePercent < 0 || revenuePercent > 100 || ourPercent < 0 || ourPercent > 100)
            throw new IllegalArgumentException("percent must be 0..100");
        long revenue = Math.multiplyExact(priceSom, revenuePercent); // som * percent = tyiyn
        long ours = (Math.multiplyExact(revenue, ourPercent) + 50) / 100; // round half up
        return new Split(revenue, ours, revenue - ours);
    }
}
