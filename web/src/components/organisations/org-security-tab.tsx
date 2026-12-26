"use client";

import { useRouter } from "next/navigation";
import { useNexxnotifyStatus } from "@/hooks/queries";
import { orgSectionHref } from "@/lib/org-sections";
import { AuthConfigCard } from "./settings/auth-config-card";
import { IdentifiersCard } from "./settings/identifiers-card";
import type { OrgSettingsTabProps } from "./settings/types";
import { VerificationFeaturesCard } from "./settings/verification-features-card";

interface OrgSecurityTabProps extends OrgSettingsTabProps {
  organisationSlug: string;
}

/**
 * NexxAuth › Sign-in & security: how this organisation's users identify
 * themselves, verify their addresses and choose passwords. Session lifetimes
 * sit with the sessions, under NexxAuth › Sessions.
 */
export function OrgSecurityTab({ platformSlug, organisationId, organisationSlug }: OrgSecurityTabProps) {
  const router = useRouter();
  const notifyStatus = useNexxnotifyStatus();
  const notifyAvailable = notifyStatus.data?.available === true;
  const scope = { platformSlug, organisationId };

  return (
    <div className="space-y-6">
      <IdentifiersCard {...scope} />
      <VerificationFeaturesCard
        {...scope}
        onNavigateToNotifications={() => router.push(orgSectionHref(organisationSlug, "templates"))}
        nexxnotifyAvailable={notifyAvailable}
        nexxnotifyChecking={notifyStatus.isLoading}
      />
      <AuthConfigCard {...scope} />
    </div>
  );
}
