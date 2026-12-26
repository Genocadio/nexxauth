"use client";

import { Suspense } from "react";
import { useParams, useSearchParams } from "next/navigation";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { OrgClientsTab } from "@/components/organisations/org-clients-tab";
import { OrgFieldsTab } from "@/components/organisations/org-fields-tab";
import { OrgKeysTab } from "@/components/organisations/org-keys-tab";
import { OrgNotificationsTab } from "@/components/organisations/org-notifications-tab";
import { OrgOverviewTab } from "@/components/organisations/org-overview-tab";
import { OrgPaymentsTab } from "@/components/organisations/org-payments-tab";
import { OrgRolesTab } from "@/components/organisations/org-roles-tab";
import { OrgSectionTabs } from "@/components/organisations/org-section-tabs";
import { OrgSecurityTab } from "@/components/organisations/org-security-tab";
import { OrgSessionsTab } from "@/components/organisations/org-sessions-tab";
import { SessionSettingsCard } from "@/components/organisations/settings/session-settings-card";
import { OrgSettingsTab } from "@/components/organisations/org-settings-tab";
import { OrgTemplatesTab } from "@/components/organisations/org-templates-tab";
import { OrgUsersTab } from "@/components/organisations/org-users-tab";
import { OrgWebhooksTab } from "@/components/organisations/org-webhooks-tab";
import { useOrganisations, usePlatformSlug } from "@/hooks/queries";
import { orgSectionHref, orgSectionTrail, resolveOrgSection, type OrgSection } from "@/lib/org-sections";
import type { OrganisationResponse } from "@/types/api";

export default function OrganisationDetailPage() {
  return (
    <Suspense fallback={null}>
      <OrganisationDetail />
    </Suspense>
  );
}

function OrganisationDetail() {
  const { organisationSlug } = useParams<{ organisationSlug: string }>();
  const platformSlug = usePlatformSlug() ?? "";
  const organisations = useOrganisations();
  const section = resolveOrgSection(useSearchParams().get("tab"));
  const org = organisations.data?.find((o) => o.slug === organisationSlug);

  return (
    <div className="flex flex-col gap-6">
      <OrgHeader org={org} organisationSlug={organisationSlug} section={section} loading={organisations.isLoading} />
      {org ? (
        <>
          <OrgSectionTabs organisationSlug={organisationSlug} section={section} />
          <SectionContent section={section} org={org} platformSlug={platformSlug} />
        </>
      ) : null}
    </div>
  );
}

function OrgHeader({
  org,
  organisationSlug,
  section,
  loading,
}: {
  org: OrganisationResponse | undefined;
  organisationSlug: string;
  section: OrgSection;
  loading: boolean;
}) {
  const name = org?.name ?? organisationSlug;
  const trail = section === "overview" ? [] : orgSectionTrail(section).map((label) => ({ label }));
  return (
    <div className="flex flex-col gap-1">
      <Breadcrumbs
        items={[
          { label: "Organisations", href: "/console/organisations" },
          { label: name, href: orgSectionHref(organisationSlug, "overview") },
          ...trail,
        ]}
      />
      <div className="flex flex-wrap items-baseline gap-2.5">
        <h1 className="text-[24px] font-semibold leading-8 tracking-[-0.4px]">{name}</h1>
        <span className="font-mono text-[12px] text-muted-foreground">
          {org ? `${org.slug} · #${org.id}` : loading ? "Loading…" : "Organisation not found"}
        </span>
      </div>
      {org?.description ? <p className="text-[13px] text-muted-foreground">{org.description}</p> : null}
    </div>
  );
}

function SectionContent({
  section,
  org,
  platformSlug,
}: {
  section: OrgSection;
  org: OrganisationResponse;
  platformSlug: string;
}) {
  const scope = { platformSlug, organisationId: org.id };
  switch (section) {
    case "overview":
      return <OrgOverviewTab {...scope} />;
    case "users":
      return <OrgUsersTab {...scope} useEmailAsUsername={org.useEmailAsUsername ?? false} />;
    case "roles":
      return <OrgRolesTab {...scope} />;
    case "fields":
      return <OrgFieldsTab {...scope} />;
    case "sessions":
      // The sessions and the rules for how long they last, side by side.
      return (
        <div className="flex flex-col gap-6">
          <OrgSessionsTab {...scope} />
          <SessionSettingsCard {...scope} />
        </div>
      );
    case "keys":
      return <OrgKeysTab {...scope} />;
    case "security":
      return <OrgSecurityTab {...scope} organisationSlug={org.slug} />;
    case "notifications":
      return <OrgNotificationsTab organisationId={org.id} />;
    case "templates":
      return <OrgTemplatesTab {...scope} />;
    case "payments":
      return <OrgPaymentsTab organisationId={org.id} />;
    case "clients":
      return <OrgClientsTab {...scope} />;
    case "webhooks":
      return <OrgWebhooksTab platformSlug={platformSlug} org={org} />;
    case "settings":
      return <OrgSettingsTab {...scope} />;
  }
}
