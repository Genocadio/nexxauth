import type { Schemas } from "@/types/schema";
import { get } from "@/lib/api-client";
import { API_BASE_URL } from "@/lib/constants";

export type OrganisationHealth = Schemas["OrganisationHealthResponse"];

export const organisationsHealthApi = {
  list: (platformSlug: string) =>
    get<OrganisationHealth[]>(`${API_BASE_URL}/${platformSlug}/organisations/health`, "platform"),
};
