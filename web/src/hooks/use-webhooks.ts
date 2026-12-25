"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { webhooksApi, type WebhookDeliveryFilter } from "@/api/webhooks";
import { usePlatformSlug } from "@/hooks/queries";
import { getErrorMessage } from "@/types/errors";

const keys = {
  all: (slug: string | undefined, organisationId: number) => ["webhooks", slug, organisationId] as const,
  list: (slug: string | undefined, organisationId: number, filter: WebhookDeliveryFilter) =>
    ["webhooks", slug, organisationId, "list", filter] as const,
  one: (slug: string | undefined, organisationId: number, deliveryId: number) =>
    ["webhooks", slug, organisationId, "one", deliveryId] as const,
};

/** While anything is still waiting to be sent, refresh to show it settle. */
const PENDING_REFRESH_MS = 5_000;

export function useWebhookDeliveries(organisationId: number, filter: WebhookDeliveryFilter) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.list(slug, organisationId, filter),
    queryFn: () => webhooksApi.deliveries(slug!, organisationId, filter),
    enabled: !!slug,
    refetchInterval: (query) =>
      query.state.data?.content.some((d) => d.status === "PENDING") ? PENDING_REFRESH_MS : false,
  });
}

export function useWebhookDelivery(organisationId: number, deliveryId: number | null) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.one(slug, organisationId, deliveryId ?? 0),
    queryFn: () => webhooksApi.delivery(slug!, organisationId, deliveryId!),
    enabled: !!slug && deliveryId !== null,
  });
}

function useWebhookAction<TVars>(
  organisationId: number,
  action: (slug: string, vars: TVars) => Promise<unknown>,
  successMessage: string,
) {
  const slug = usePlatformSlug();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (vars: TVars) => action(slug!, vars),
    onSuccess: () => {
      toast.success(successMessage);
      return qc.invalidateQueries({ queryKey: keys.all(slug, organisationId) });
    },
    onError: (error) => toast.error(getErrorMessage(error)),
  });
}

export function useRedeliverWebhook(organisationId: number) {
  return useWebhookAction<number>(
    organisationId,
    (slug, deliveryId) => webhooksApi.redeliver(slug, organisationId, deliveryId),
    "Queued to send again",
  );
}

export function useSendTestWebhook(organisationId: number) {
  return useWebhookAction<void>(
    organisationId,
    (slug) => webhooksApi.sendTest(slug, organisationId),
    "Test event queued",
  );
}
