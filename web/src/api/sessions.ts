import { del, get } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type {
  OrganisationSessionResponse,
  OrganisationSessionSummaryResponse,
  PageResponse,
  SessionTimelineEvent,
} from "@/types/api";

/** Narrows the sessions list; `clientKey` "__none__" means sessions opened without a client. */
export interface SessionListParams {
  userId?: number;
  clientKey?: string;
  /** Page index, from 0. */
  page?: number;
  size?: number;
}

function filterQuery(filter: SessionListParams): URLSearchParams {
  const params = new URLSearchParams();
  if (filter.userId != null) params.set("userId", String(filter.userId));
  if (filter.clientKey) params.set("clientKey", filter.clientKey);
  if (filter.page) params.set("page", String(filter.page));
  if (filter.size) params.set("size", String(filter.size));
  return params;
}

function withQuery(base: string, params: URLSearchParams): string {
  const qs = params.toString();
  return qs ? `${base}?${qs}` : base;
}

export const sessionsApi = {
  list: (platformSlug: string, organisationId: number, filter: SessionListParams = {}) =>
    get<PageResponse<OrganisationSessionResponse>>(
      withQuery(endpoints.sessions(platformSlug, organisationId).list, filterQuery(filter)),
      "platform",
    ),
  summary: (platformSlug: string, organisationId: number, filter: Pick<SessionListParams, "userId" | "clientKey"> = {}) =>
    get<OrganisationSessionSummaryResponse>(
      withQuery(endpoints.sessions(platformSlug, organisationId).summary, filterQuery(filter)),
      "platform",
    ),

  revoke: (platformSlug: string, organisationId: number, sessionId: string) =>
    del<void>(endpoints.sessions(platformSlug, organisationId).revoke(sessionId), "platform"),

  revokeAllForUser: (platformSlug: string, organisationId: number, userId: number) =>
    del<void>(endpoints.sessions(platformSlug, organisationId).revokeAllForUser(userId), "platform"),

  timeline: (platformSlug: string, organisationId: number, sessionId: string) =>
    get<SessionTimelineEvent[]>(
      `${endpoints.sessions(platformSlug, organisationId).list}/${sessionId}/timeline`,
      "platform",
    ),
};
