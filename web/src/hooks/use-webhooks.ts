"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { webhooksApi, type WebhookDeliveryFilter } from "@/api/webhooks";
import type { WebhookEndpointRequest } from "@/lib/webhook-endpoints";
import { usePlatformSlug } from "@/hooks/queries";
import { getErrorMessage } from "@/types/errors";

const keys = {
  all: (slug: string | undefined, organisationId: number) => ["webhooks", slug, organisationId] as const,
  list: (slug: string | undefined, organisationId: number, filter: WebhookDeliveryFilter) =>
    ["webhooks", slug, organisationId, "list", filter] as const,
  one: (slug: string | undefined, organisationId: number, deliveryId: number) =>
    ["webhooks", slug, organisationId, "one", deliveryId] as const,
  endpoints: (slug: string | undefined, organisationId: number) =>
    ["webhooks", slug, organisationId, "endpoints"] as const,
};

/** The event catalog: it only changes with a release. */
export function useWebhookEvents(organisationId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: ["webhooks", slug, organisationId, "events"] as const,
    queryFn: () => webhooksApi.events(slug!, organisationId),
    enabled: !!slug,
    staleTime: Infinity,
  });
}

/** The organisation's webhook endpoints and their limits. */
export function useWebhookEndpoints(organisationId: number) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: keys.endpoints(slug, organisationId),
    queryFn: () => webhooksApi.endpoints(slug!, organisationId),
    enabled: !!slug,
  });
}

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

export function useAddWebhookEndpoint(organisationId: number) {
  return useWebhookAction<WebhookEndpointRequest>(
    organisationId,
    (slug, body) => webhooksApi.addEndpoint(slug, organisationId, body),
    "Endpoint added",
  );
}

export function useUpdateWebhookEndpoint(organisationId: number) {
  return useWebhookAction<{ endpointId: number; body: WebhookEndpointRequest }>(
    organisationId,
    (slug, { endpointId, body }) => webhooksApi.updateEndpoint(slug, organisationId, endpointId, body),
    "Endpoint saved",
  );
}

export function useRemoveWebhookEndpoint(organisationId: number) {
  return useWebhookAction<number>(
    organisationId,
    (slug, endpointId) => webhooksApi.removeEndpoint(slug, organisationId, endpointId),
    "Endpoint removed",
  );
}

export function useTestWebhookEndpoint(organisationId: number) {
  return useWebhookAction<number>(
    organisationId,
    (slug, endpointId) => webhooksApi.testEndpoint(slug, organisationId, endpointId),
    "Test event queued",
  );
}
