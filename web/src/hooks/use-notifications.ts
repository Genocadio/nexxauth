"use client";

import { useQuery } from "@tanstack/react-query";
import { notificationsApi, type NotificationFilter } from "@/api/notifications";
import { usePlatformSlug } from "@/hooks/queries";

export function useNotificationDeliveries(organisationId: number, filter: NotificationFilter) {
  const slug = usePlatformSlug();
  return useQuery({
    queryKey: ["notifications", slug, organisationId, filter] as const,
    queryFn: () => notificationsApi.deliveries(slug!, organisationId, filter),
    enabled: !!slug,
  });
}
