package kg.autohelp;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void seventyPercentOfThePrice() {
        assertEquals(new Money.Split(150_000, 105_000, 45_000), Money.split(1500, 100, 70));
    }

    @Test
    void seventyPercentOfACommission() {
        assertEquals(new Money.Split(22_500, 15_750, 6_750), Money.split(1500, 15, 70));
    }

    @Test
    void nothingIsLostWhenRounding() {
        for (long price = 0; price <= 5000; price++) {
            Money.Split s = Money.split(price, 13, 70);
            assertEquals(s.revenue(), s.ours() + s.partner());
        }
    }

    @Test
    void badNumbersAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> Money.split(-1, 100, 70));
        assertThrows(IllegalArgumentException.class, () -> Money.split(100, 101, 70));
    }

    @Test
    void finishedOrdersCannotChange() {
        for (OrderStatus next : OrderStatus.values()) {
            assertFalse(OrderStatus.completed.canBecome(next));
            assertFalse(OrderStatus.cancelled.canBecome(next));
        }
        assertFalse(OrderStatus.accepted.canBecome(OrderStatus.completed));
    }
}
