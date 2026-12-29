"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { nexxpayApi, type CreatePaymentBody, type OrgPaymentMethod, type PaymentMethod, type PlatformPaymentMethod } from "@/api/nexxpay";
import { usePlatformSlug } from "@/hooks/queries";

const keys = {
  platform: (slug?: string) => ["nexxpay", "platform", slug] as const,
  org: (slug: string | undefined, organisationId: number) => ["nexxpay", "org", slug, organisationId] as const,
  payments: (slug: string | undefined, organisationId: number) => ["nexxpay", "payments", slug, organisationId] as const,
  needsReview: (slug: string | undefined, organisationId: number) =>
    ["nexxpay", "payments", slug, organisationId, "needs-review"] as const,
  events: (slug: string | undefined, organisationId: number, paymentId: number) =>
    ["nexxpay", "payments", slug, organisationId, paymentId, "events"] as const,
};

/** How often a list holding pending payments refreshes, to show them settle. */
const PENDING_REFRESH_MS = 5_000;

export function useNexxpayConfig() {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.platform(slug),
    queryFn: () => nexxpayApi.platformConfig(slug!),
    enabled: !!slug,
    retry: false,
  });
}

/** Changing a platform method changes what every tenant sees, so all NexxPay data refreshes. */
export function useUpdatePlatformPaymentMethod() {
  const slug = usePlatformSlug();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ method, ...body }: Pick<PlatformPaymentMethod, "method" | "enabled" | "allowByok">) =>
      nexxpayApi.updatePlatformMethod(slug!, method, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: ["nexxpay"] }),
  });
}

export function useOrgPayments(organisationId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.org(slug, organisationId),
    queryFn: () => nexxpayApi.orgConfig(slug!, organisationId),
    enabled: !!slug,
    retry: false,
  });
}

export function useOrgPaymentList(organisationId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.payments(slug, organisationId),
    queryFn: () => nexxpayApi.payments(slug!, organisationId),
    enabled: !!slug,
    refetchInterval: (query) =>
      query.state.data?.content.some((p) => p.status === "PENDING") ? PENDING_REFRESH_MS : false,
  });
}

/** Payments a provider reported as successful after they had ended: money may have moved. */
export function useOrgPaymentsNeedingReview(organisationId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.needsReview(slug, organisationId),
    queryFn: () => nexxpayApi.payments(slug!, organisationId, true),
    enabled: !!slug,
  });
}

/** Closing a review changes the payment, its history and the review list: refresh them all. */
export function useResolvePaymentReview(organisationId: number) {
  const slug = usePlatformSlug();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ paymentId, note }: { paymentId: number; note: string }) =>
      nexxpayApi.resolveReview(slug!, organisationId, paymentId, { note }),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.payments(slug, organisationId) }),
  });
}

export function usePaymentEvents(organisationId: number, paymentId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.events(slug, organisationId, paymentId),
    queryFn: () => nexxpayApi.paymentEvents(slug!, organisationId, paymentId),
    enabled: !!slug,
  });
}

export function useOrgPaymentMutations(organisationId: number) {
  const slug = usePlatformSlug();
  const qc = useQueryClient();
  const refreshConfig = () => qc.invalidateQueries({ queryKey: keys.org(slug, organisationId) });

  const updateMethod = useMutation({
    mutationFn: ({ method, ...body }: Pick<OrgPaymentMethod, "method" | "enabled" | "mode">) =>
      nexxpayApi.updateOrgMethod(slug!, organisationId, method, body),
    onSuccess: refreshConfig,
  });
  const setCredentials = useMutation({
    mutationFn: ({ method, credentials }: { method: PaymentMethod; credentials: Record<string, string> }) =>
      nexxpayApi.setCredentials(slug!, organisationId, method, credentials),
    onSuccess: refreshConfig,
  });
  const removeCredentials = useMutation({
    mutationFn: (method: PaymentMethod) => nexxpayApi.removeCredentials(slug!, organisationId, method),
    onSuccess: refreshConfig,
  });
  const testCredentials = useMutation({
    mutationFn: (method: PaymentMethod) => nexxpayApi.testCredentials(slug!, organisationId, method),
  });
  const createPayment = useMutation({
    mutationFn: (body: CreatePaymentBody) => nexxpayApi.createPayment(slug!, organisationId, body),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.payments(slug, organisationId) }),
  });
  return { updateMethod, setCredentials, removeCredentials, testCredentials, createPayment };
}

/** Nexxpay's state for service cards: off until the deployment switches it on. */
export function useNexxpayStatus(): "Checking" | "Coming soon" | "Sandbox" | "Active" {
  const config = useNexxpayConfig();
  if (config.isLoading) return "Checking";
  if (!config.data?.enabled) return "Coming soon";
  return config.data.sandbox ? "Sandbox" : "Active";
}
