import { del, get, post, put } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";

export type PaymentMethod = "MOMO" | "AIRTEL_MONEY" | "CARD";
export type PaymentMode = "MANAGED" | "BYOK";
export type PaymentStatus = "PENDING" | "SUCCEEDED" | "FAILED" | "EXPIRED";
export type PaymentFailureCode =
  | "DECLINED"
  | "INSUFFICIENT_FUNDS"
  | "PAYER_INVALID"
  | "LIMIT_EXCEEDED"
  | "EXPIRED"
  | "METHOD_UNAVAILABLE"
  | "PROVIDER_ERROR";
export type PaymentEventSource = "API" | "PROVIDER" | "STATUS_CHECK" | "SYSTEM";

export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = {
  MOMO: "MTN MoMo",
  AIRTEL_MONEY: "Airtel Money",
  CARD: "Card",
};

export type PlatformPaymentMethod = {
  method: PaymentMethod;
  offered: boolean;
  enabled: boolean;
  allowByok: boolean;
};

export type NexxpayConfig = {
  enabled: boolean;
  sandbox: boolean;
  currencies: string[];
  methods: PlatformPaymentMethod[];
};

export type OrgPaymentMethod = {
  method: PaymentMethod;
  available: boolean;
  byokAllowed: boolean;
  enabled: boolean;
  mode: PaymentMode;
  credentialsSet: boolean;
  credentialsUpdatedAt: string | null;
  ready: boolean;
};

export type OrgPaymentsConfig = Omit<NexxpayConfig, "methods"> & { methods: OrgPaymentMethod[] };

export type Payment = {
  id: number;
  method: PaymentMethod;
  mode: PaymentMode;
  amount: number;
  currency: string;
  status: PaymentStatus;
  failureCode: PaymentFailureCode | null;
  failureReason: string | null;
  payer: string | null;
  reference: string | null;
  description: string | null;
  sandbox: boolean;
  requestedBy: string | null;
  createdAt: string;
  updatedAt: string;
  completedAt: string | null;
};

/** One step in a payment's history. */
export type PaymentEvent = {
  status: PaymentStatus;
  failureCode: PaymentFailureCode | null;
  message: string | null;
  source: PaymentEventSource;
  at: string;
};

export type PaymentPage = { content: Payment[]; totalElements: number };

export type CreatePaymentBody = Pick<Payment, "method" | "amount" | "currency"> &
  Partial<Pick<Payment, "payer" | "reference" | "description">>;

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

  removeCredentials: (platformSlug: string, organisationId: number, method: PaymentMethod) =>
    del<OrgPaymentMethod>(endpoints.nexxpay(platformSlug, organisationId).credentials(method), "platform"),

  payments: (platformSlug: string, organisationId: number) =>
    get<PaymentPage>(`${endpoints.nexxpay(platformSlug, organisationId).payments}?size=20`, "platform"),

  paymentEvents: (platformSlug: string, organisationId: number, paymentId: number) =>
    get<PaymentEvent[]>(endpoints.nexxpay(platformSlug, organisationId).paymentEvents(paymentId), "platform"),

  createPayment: (platformSlug: string, organisationId: number, body: CreatePaymentBody) =>
    post<Payment>(endpoints.nexxpay(platformSlug, organisationId).payments, body, "platform"),
};
