package com.nexxserve.nexxauth.controller.organisation;

import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;
import com.nexxserve.nexxauth.service.payment.PaymentAccess;
import com.nexxserve.nexxauth.dto.request.CreatePaymentRequest;
import com.nexxserve.nexxauth.dto.request.ResolvePaymentReviewRequest;
import com.nexxserve.nexxauth.dto.response.PaymentEventResponse;
import com.nexxserve.nexxauth.dto.response.PaymentResponse;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.security.client.ClientPrincipal;
import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;
import com.nexxserve.nexxauth.service.payment.PaymentService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * A tenant's payments. Created by its backend (a SERVER client:
 * {@code POST /{slug}/organisations/payments} with {@code X-Client-Id} and the
 * client token) or by a super user from the console. Send an
 * {@code Idempotency-Key} (required from a backend) so a retried request
 * never charges twice; a repeat must match method, amount, currency, payer and
 * reference, or it is refused with 409.
 *
 * <p>Creating answers {@code 201} when the payment already has its final
 * status (SUCCEEDED, or FAILED with a reason), {@code 202} while it is still
 * PENDING (poll {@code Location} or wait for the webhook), and {@code 200} for
 * a repeat of an earlier request with the same key. A declined payment is
 * still {@code 201}: the payment exists; its status says it failed.
 */
@RestController
@Tag(name = OpenApiConfig.PAYMENTS)
@RequestMapping("/{platformSlug}/organisations/{organisationId}/payments")
public class OrganisationPaymentController {

    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final PaymentAccess paymentAccess;
    private final PaymentService payments;

    public OrganisationPaymentController(PlatformAccess platformAccess, OrganisationAccess organisationAccess,
                                         PaymentAccess paymentAccess, PaymentService payments) {
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.paymentAccess = paymentAccess;
        this.payments = payments;
    }

    @Operation(summary = "Create a payment",
            description = "Who may call: your SERVER client given PAYMENTS (then `Idempotency-Key` is required), "
                    + "or a platform super user. The payment is final at once (201), or PENDING until the payer "
                    + "confirms (202: poll `Location` or wait for the PAYMENT_* webhook). A repeat with the same "
                    + "key returns the first payment (200).")
    @ApiResponse(responseCode = "201", description = "Final at once: SUCCEEDED, or FAILED with its reason")
    @ApiResponse(responseCode = "202", description = "PENDING: the payer still has to confirm")
    @ApiResponse(responseCode = "200", description = "A repeat of an earlier request with this Idempotency-Key")
    @ApiResponse(responseCode = "409", description = "The key was used for a different payment, or the method "
            + "is not ready for this organisation (the message says why)")
    @ApiResponse(responseCode = "429", description = "Over the organisation's payment rate; `Retry-After` says "
            + "when to try again")
    @PostMapping
    public ResponseEntity<PaymentResponse> create(@PathVariable String platformSlug,
                                                  @PathVariable Long organisationId,
                                                  @AuthenticationPrincipal OrgActor requester,
                                                  @Parameter(description = "Your id for this payment "
                                                          + "attempt; send the same one when retrying. Required "
                                                          + "from a backend.", example = "order-4711-attempt-1")
                                                  @RequestHeader(name = "Idempotency-Key", required = false)
                                                  String idempotencyKey,
                                                  @Valid @RequestBody CreatePaymentRequest request) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        paymentAccess.requirePaymentWrite(platform, organisation, requester);
        if (requester instanceof ClientPrincipal && (idempotencyKey == null || idempotencyKey.isBlank())) {
            // A backend's network retry must never charge twice.
            throw new BadRequestException("Idempotency-Key header is required");
        }
        PaymentService.Created result = payments.create(organisation, request, idempotencyKey,
                requester.auditName());
        PaymentResponse payment = result.payment();
        HttpStatus status = !result.created() ? HttpStatus.OK
                : payment.status().isFinal() ? HttpStatus.CREATED : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status)
                .location(URI.create("/" + platformSlug + "/organisations/" + organisationId
                        + "/payments/" + payment.id()))
                .body(payment);
    }

    @Operation(summary = "List payments", description = "Newest first. Who may call: your SERVER client "
            + "given PAYMENTS, or any platform member.")
    @GetMapping
    public PageResponse<PaymentResponse> list(@PathVariable String platformSlug,
                                      @PathVariable Long organisationId,
                                      @AuthenticationPrincipal OrgActor requester,
                                      @RequestParam(required = false) PaymentStatus status,
                                      @RequestParam(defaultValue = "false") boolean needsReview,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return PageResponse.of(payments.list(readable(platformSlug, organisationId, requester), status, needsReview, page, size));
    }

    @Operation(summary = "Get a payment", description = "Who may call: your SERVER client given PAYMENTS, "
            + "or any platform member.")
    @GetMapping("/{paymentId}")
    public PaymentResponse get(@PathVariable String platformSlug,
                               @PathVariable Long organisationId,
                               @PathVariable Long paymentId,
                               @AuthenticationPrincipal OrgActor requester) {
        return payments.get(readable(platformSlug, organisationId, requester), paymentId);
    }

    /** Every status the payment reached, oldest first, with why. */
    @Operation(summary = "A payment's history", description = "Every status it reached, oldest first, "
            + "with its source and message. Who may call: your SERVER client given PAYMENTS, or any platform member.")
    @GetMapping("/{paymentId}/events")
    public List<PaymentEventResponse> events(@PathVariable String platformSlug,
                                             @PathVariable Long organisationId,
                                             @PathVariable Long paymentId,
                                             @AuthenticationPrincipal OrgActor requester) {
        return payments.events(readable(platformSlug, organisationId, requester), paymentId);
    }

    /** Clears the review flag after the tenant refunded or reconciled the payment. */
    @Operation(summary = "Close a payment's review", description = "Clears `needsReview` once you refunded or "
            + "reconciled a late success; the status itself never changes. Who may call: your SERVER client "
            + "given PAYMENTS, or a platform super user.")
    @PostMapping("/{paymentId}/review")
    public PaymentResponse resolveReview(@PathVariable String platformSlug,
                                         @PathVariable Long organisationId,
                                         @PathVariable Long paymentId,
                                         @AuthenticationPrincipal OrgActor requester,
                                         @Valid @RequestBody ResolvePaymentReviewRequest request) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        paymentAccess.requirePaymentWrite(platform, organisation, requester);
        return payments.resolveReview(organisation, paymentId, request.note(), requester.auditName());
    }

    private Organisation readable(String platformSlug, Long organisationId, OrgActor requester) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        paymentAccess.requirePaymentRead(platform, organisation, requester);
        return organisation;
    }
}
