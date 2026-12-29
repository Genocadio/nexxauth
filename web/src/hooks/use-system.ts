import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { SystemApiError, systemApi, type PaymentGroupBy, type SystemPaymentFilter } from "@/api/system";
import { getErrorMessage } from "@/types/errors";

const KEYS = {
  overview: ["system", "overview"] as const,
  platforms: ["system", "platforms"] as const,
  platform: (slug: string) => ["system", "platform", slug] as const,
  notify: ["system", "nexxnotify"] as const,
  nexxpay: ["system", "nexxpay"] as const,
  platformRates: (slug: string) => ["system", "nexxpay", "rates", slug] as const,
  payments: ["system", "nexxpay", "payments"] as const,
};

function isExpired(error: unknown): boolean {
  return error instanceof SystemApiError && error.status === 401;
}

/** Sends the owner back to sign-in as soon as any owner request finds the session over. */
export function useReturnToSignInWhenExpired() {
  const router = useRouter();
  const queryClient = useQueryClient();
  useEffect(() => {
    const expired = () => router.replace("/system/sign-in");
    const unsubscribeQueries = queryClient.getQueryCache().subscribe((event) => {
      if (event.type === "updated" && isExpired(event.query.state.error)) expired();
    });
    const unsubscribeMutations = queryClient.getMutationCache().subscribe((event) => {
      if (event.type === "updated" && isExpired(event.mutation?.state.error)) expired();
    });
    return () => {
      unsubscribeQueries();
      unsubscribeMutations();
    };
  }, [queryClient, router]);
}

export function useSystemMe() {
  // Re-checked every minute, so an expired session is noticed without a click.
  return useQuery({ queryKey: ["system", "me"], queryFn: systemApi.me, retry: false, refetchInterval: 60_000 });
}

export function useSystemOverview() {
  return useQuery({ queryKey: KEYS.overview, queryFn: systemApi.overview });
}

export function useSystemPlatforms() {
  return useQuery({ queryKey: KEYS.platforms, queryFn: systemApi.platforms });
}

export function useSystemPlatform(slug: string) {
  return useQuery({ queryKey: KEYS.platform(slug), queryFn: () => systemApi.platform(slug) });
}

export function useSystemNotifyConfig() {
  return useQuery({ queryKey: KEYS.notify, queryFn: systemApi.notifyConfig, retry: false });
}

/**
 * A change to one platform: reloads that platform and the list afterwards,
 * and reports the outcome. `done` is the success message.
 */
export function usePlatformChange<V>(slug: string, change: (vars: V) => Promise<unknown>, done: (vars: V) => string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: change,
    onSuccess: async (_data, vars) => {
      toast.success(done(vars));
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: KEYS.platform(slug) }),
        queryClient.invalidateQueries({ queryKey: KEYS.platforms }),
      ]);
    },
    onError: (e) => toast.error(getErrorMessage(e)),
  });
}

export function useSystemNexxpayConfig() {
  return useQuery({ queryKey: KEYS.nexxpay, queryFn: systemApi.nexxpayConfig, retry: false });
}

export function usePlatformPaymentRates(slug: string) {
  return useQuery({ queryKey: KEYS.platformRates(slug), queryFn: () => systemApi.platformPaymentRates(slug) });
}

export function useSystemPayments(filter: SystemPaymentFilter, page: number) {
  return useQuery({
    queryKey: [...KEYS.payments, "list", filter, page],
    queryFn: () => systemApi.payments(filter, page),
    placeholderData: keepPreviousData,
  });
}

export function useSystemPaymentSummary(filter: SystemPaymentFilter, groupBy: PaymentGroupBy) {
  return useQuery({
    queryKey: [...KEYS.payments, "summary", filter, groupBy],
    queryFn: () => systemApi.paymentSummary(filter, groupBy),
    placeholderData: keepPreviousData,
  });
}

export function useSystemPaymentEvents(id: number | null) {
  return useQuery({
    queryKey: [...KEYS.payments, "events", id],
    queryFn: () => systemApi.paymentEvents(id ?? 0),
    enabled: id !== null,
  });
}

/** A change to NexxPay's setup (offered methods, NexxPay's own keys); reloads it afterwards. */
export function useNexxpayChange<V>(change: (vars: V) => Promise<unknown>, done: (vars: V) => string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: change,
    onSuccess: async (_data, vars) => {
      toast.success(done(vars));
      await queryClient.invalidateQueries({ queryKey: KEYS.nexxpay });
    },
    onError: (e) => toast.error(getErrorMessage(e)),
  });
}

/** A change to the shared NexxNotify setup; reloads it afterwards. */
export function useNotifyChange<V>(change: (vars: V) => Promise<unknown>, done: (vars: V) => string) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: change,
    onSuccess: async (_data, vars) => {
      toast.success(done(vars));
      await queryClient.invalidateQueries({ queryKey: KEYS.notify });
    },
    onError: (e) => toast.error(getErrorMessage(e)),
  });
}
