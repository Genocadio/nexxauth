import type { Schemas } from "@/types/schema";
import { del, get, post, put } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";

export type PaymentMethod = Schemas["PaymentResponse"]["method"];
export type PaymentMode = Schemas["PaymentResponse"]["mode"];
export type PaymentStatus = Schemas["PaymentResponse"]["status"];
export type PaymentFailureCode = NonNullable<Schemas["PaymentResponse"]["failureCode"]>;
export type PaymentEventSource = Schemas["PaymentEventResponse"]["source"];

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  MOMO: "MTN MoMo",
  AIRTEL_MONEY: "Airtel Money",
  CARD: "Card",
};

export type PlatformPaymentMethod = Schemas["PlatformPaymentMethodResponse"];

export type NexxpayConfig = Schemas["NexxpayConfigResponse"];

export type OrgPaymentMethod = Schemas["OrganisationPaymentMethodResponse"];

export type OrgPaymentsConfig = Schemas["OrganisationPaymentsConfigResponse"];

export type Payment = Schemas["PaymentResponse"];

/** The answer to a key test: ok, or what the provider said was wrong. */
export type PaymentKeysTest = Schemas["PaymentKeysTestResponse"];

/** One step in a payment's history. */
export type PaymentEvent = Schemas["PaymentEventResponse"];

export type PaymentPage = Schemas["PageResponsePaymentResponse"];

export type CreatePaymentBody = Schemas["CreatePaymentRequest"];

export type ResolvePaymentReviewBody = Schemas["ResolvePaymentReviewRequest"];

export const nexxpayApi = {
  platformConfig: (platformSlug: string) =>
    get<NexxpayConfig>(endpoints.services(platformSlug).nexxpayConfig, "platform"),

  updatePlatformMethod: (platformSlug: string, method: PaymentMethod, body: Pick<PlatformPaymentMethod, "enabled" | "allowByok">) =>
    put<PlatformPaymentMethod>(endpoints.services(platformSlug).nexxpayMethod(method), body, "platform"),

  orgConfig: (platformSlug: string, organisationId: number) =>
    get<OrgPaymentsConfig>(endpoints.nexxpay(platformSlug, organisationId).config, "platform"),

  updateOrgMethod: (platformSlug: string, organisationId: number, method: PaymentMethod, body: Pick<OrgPaymentMethod, "enabled" | "mode">) =>
    put<OrgPaymentMethod>(endpoints.nexxpay(platformSlug, organisationId).method(method), body, "platform"),

  setCredentials: (platformSlug: string, organisationId: number, method: PaymentMethod, credentials: Record<string, string>) =>
    put<OrgPaymentMethod>(endpoints.nexxpay(platformSlug, organisationId).credentials(method), { credentials }, "platform"),

  testCredentials: (platformSlug: string, organisationId: number, method: PaymentMethod) =>
    post<PaymentKeysTest>(endpoints.nexxpay(platformSlug, organisationId).testCredentials(method), undefined, "platform"),

  removeCredentials: (platformSlug: string, organisationId: number, method: PaymentMethod) =>
    del<OrgPaymentMethod>(endpoints.nexxpay(platformSlug, organisationId).credentials(method), "platform"),

  /** The latest 20 payments; with `needsReview`, only those still waiting for a review. */
  payments: (platformSlug: string, organisationId: number, needsReview = false) =>
    get<PaymentPage>(
      `${endpoints.nexxpay(platformSlug, organisationId).payments}?size=20${needsReview ? "&needsReview=true" : ""}`,
      "platform",
    ),

  /** Closes a review once the late success was refunded or reconciled; the note is kept in the history. */
  resolveReview: (platformSlug: string, organisationId: number, paymentId: number, body: ResolvePaymentReviewBody) =>
    post<Payment>(endpoints.nexxpay(platformSlug, organisationId).paymentReview(paymentId), body, "platform"),

  paymentEvents: (platformSlug: string, organisationId: number, paymentId: number) =>
    get<PaymentEvent[]>(endpoints.nexxpay(platformSlug, organisationId).paymentEvents(paymentId), "platform"),

  createPayment: (platformSlug: string, organisationId: number, body: CreatePaymentBody) =>
    post<Payment>(endpoints.nexxpay(platformSlug, organisationId).payments, body, "platform"),
};
