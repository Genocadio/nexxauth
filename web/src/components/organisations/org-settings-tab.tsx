"use client";

import { DangerZoneCard } from "./settings/danger-zone-card";
import type { OrgSettingsTabProps } from "./settings/types";

/**
 * Settings › General: what concerns the organisation itself rather than one
 * service. Name and description are edited from the overview.
 */
export function OrgSettingsTab(scope: OrgSettingsTabProps) {
  return <DangerZoneCard {...scope} />;
}
