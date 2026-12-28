package kg.autohelp;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api")
public class ApiController {
    private static final String CUSTOMER = "hasRole('customer')";
    private static final String PROVIDER = "hasRole('provider')";
    private static final String BOTH = "hasAnyRole('customer','provider')";

    public record VerificationRequest(@NotBlank String status) {}

    private final OrderService orders;
    private final ProviderService providers;
    private final Prices prices;

    ApiController(OrderService orders, ProviderService providers, Prices prices) {
        this.prices = prices;
        this.orders = orders;
        this.providers = providers;
    }

    private static OrderService.User user(Jwt jwt) {
        return new OrderService.User(jwt.getSubject(), jwt.getClaimAsString("role"));
    }

    @Operation(summary = "Fixed prices in som")
    @PreAuthorize(BOTH) @GetMapping("/prices")
    java.util.Map<String, Long> prices() {
        return prices.all();
    }

    @Operation(summary = "Provider: create or change own profile")
    @PreAuthorize(PROVIDER) @PutMapping("/providers/me")
    Dto.Provider saveProfile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Dto.ProviderProfile body) {
        return providers.save(jwt.getSubject(), body);
    }

    @Operation(summary = "Provider: send current position")
    @PreAuthorize(PROVIDER) @PutMapping("/providers/me/location")
    void move(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Dto.Location body) {
        providers.move(jwt.getSubject(), body);
    }

    @Operation(summary = "Find nearby providers sorted by distance")
    @PreAuthorize(BOTH) @GetMapping("/providers/nearby")
    List<Dto.NearbyProvider> nearby(
            @RequestParam @DecimalMin("-90") @DecimalMax("90") double lat,
            @RequestParam @DecimalMin("-180") @DecimalMax("180") double lng,
            @RequestParam(defaultValue = "15") @Positive double radiusKm,
            @RequestParam(defaultValue = "true") boolean onlyFresh
    ) {
        return providers.findNearby(lat, lng, radiusKm, onlyFresh);
    }

    @Operation(summary = "Public card of a provider")
    @PreAuthorize(BOTH) @GetMapping("/providers/{id}")
    Dto.Provider provider(@PathVariable String id) {
        return providers.get(id);
    }

    @Operation(summary = "Customer: create an order")
    @PreAuthorize(CUSTOMER) @PostMapping("/orders")
    Dto.Order create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Dto.Draft body) {
        return orders.create(user(jwt), body);
    }

    @Operation(summary = "My orders (providers also see open requests)")
    @PreAuthorize(BOTH) @GetMapping("/orders")
    List<Dto.Order> list(@AuthenticationPrincipal Jwt jwt) {
        return orders.list(user(jwt));
    }

    @Operation(summary = "One order with offers. Poll every 2-3 seconds")
    @PreAuthorize(BOTH) @GetMapping("/orders/{id}")
    Dto.Order get(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return orders.get(user(jwt), id);
    }

    @Operation(summary = "Provider: respond to an order (price is fixed)")
    @PreAuthorize(PROVIDER) @PutMapping("/orders/{id}/offer")
    void offer(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody Dto.NewOffer body) {
        orders.offer(user(jwt), id, body);
    }

    @Operation(summary = "Customer: accept an offer")
    @PreAuthorize(CUSTOMER) @PostMapping("/orders/{id}/accept")
    Dto.Order accept(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody Dto.Accept body) {
        return orders.accept(user(jwt), id, body);
    }

    @Operation(summary = "Provider: enroute, inprogress, completed. Both: cancelled")
    @PreAuthorize(BOTH) @PostMapping("/orders/{id}/status")
    Dto.Order status(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody Dto.NewStatus body) {
        return orders.changeStatus(user(jwt), id, body.status());
    }

    @Operation(summary = "Customer: rate a completed order")
    @PreAuthorize(CUSTOMER) @PostMapping("/orders/{id}/rating")
    void rate(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @Valid @RequestBody Dto.Rating body) {
        orders.rate(user(jwt), id, body.rating());
    }

    @Operation(summary = "Chat: messages newer than 'after'. Poll every 2-3 seconds")
    @PreAuthorize(BOTH) @GetMapping("/orders/{id}/chat/{providerId}")
    List<Dto.Message> messages(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                               @PathVariable String providerId, @RequestParam(defaultValue = "0") long after) {
        return orders.messages(user(jwt), id, providerId, after);
    }

    @Operation(summary = "Chat: send a message")
    @PreAuthorize(BOTH) @PostMapping("/orders/{id}/chat/{providerId}")
    Dto.Message send(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
                     @PathVariable String providerId, @Valid @RequestBody Dto.NewMessage body) {
        return orders.send(user(jwt), id, providerId, body.text());
    }

    @Operation(summary = "Admin: set provider verification status (pending, approved, rejected)")
    @PreAuthorize("hasRole('admin')")
    @PutMapping("/admin/providers/{id}/verification")
    void setProviderVerification(@PathVariable String id, @Valid @RequestBody VerificationRequest body) {
        providers.setVerificationStatus(id, body.status());
    }

    @Operation(summary = "Admin: completed orders and shares for a period")
    @PreAuthorize("hasRole('admin')") @GetMapping("/admin/settlements")
    Dto.Report report(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to) {
        return orders.report(from, to);
    }
}
