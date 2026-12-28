package kg.autohelp;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.List;

/** Shapes of the JSON. Field names follow src/lib/types.ts in the frontend. */
public final class Dto {
    private Dto() {}

    public record Place(@NotBlank @Size(max = 64) String id, @NotBlank @Size(max = 200) String name,
                        @NotNull @Size(max = 300) String address,
                        @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}

    public record Draft(@NotNull @Pattern(regexp = "tow|battery|tire|fuel|mechanic") String service,
                        @NotNull @Valid Place pickup, @Valid Place destination,
                        @NotNull @Size(max = 2000) String description,
                        @Size(max = 3_000_000) String photo,
                        Boolean urgent) {}

    public record ProviderProfile(@NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 30) String phone,
                                  @Size(max = 100) String tow, @Size(max = 100) String van) {}

    public record Location(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                           @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}

    public record Provider(String id, String name, String phone, String tow, String van,
                           Double lat, Double lng, Double rating, long completed,
                           OffsetDateTime locationUpdatedAt, boolean locationFresh) {}

    public record NearbyProvider(Provider provider, double distanceKm, long ageSeconds) {}

    public record NewOffer(@Min(1) @Max(600) int eta,
                           @DecimalMin("0") double distance) {}

    public record Offer(String providerId, long price, int eta, double distance) {}

    /** price must equal the offer the customer sees, so a last-second change cannot surprise them. */
    public record Accept(@NotBlank String providerId, @Min(1) long price) {}

    public record NewStatus(@NotNull OrderStatus status) {}

    public record Rating(@Min(1) @Max(5) int rating) {}

    public record NewMessage(@NotBlank @Size(max = 1000) String text) {}

    public record Message(long id, String from, String text, OffsetDateTime date) {}

    public record Order(String id, String service, Place pickup, Place destination, String description, String photo,
                        long price, boolean urgent, OrderStatus status, List<Offer> offers, int round,
                        String providerId, Long agreed, double progress, Integer rating, OffsetDateTime date,
                        Provider provider) {}

    /** Money is in som, with tyiyn after the dot. */
    public record Settlement(String orderId, String providerId, long price, int revenuePercent, int ourPercent,
                             java.math.BigDecimal revenue, java.math.BigDecimal ours,
                             java.math.BigDecimal partner, OffsetDateTime completedAt) {}

    public record Report(int orders, java.math.BigDecimal revenue, java.math.BigDecimal ours,
                         java.math.BigDecimal partner, List<Settlement> items) {}
}
