"use client";

import { use } from "react";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { PageHeader } from "@/components/shared/page-header";
import { PlatformMembersCard } from "@/components/system/platform-members-card";
import { PlatformPaymentRatesCard } from "@/components/system/platform-payment-rates-card";
import { PlatformOrganisationsCard } from "@/components/system/platform-organisations-card";
import { PlatformServicesCard } from "@/components/system/platform-services-card";
import { PlatformSignInCard } from "@/components/system/platform-sign-in-card";
import { useSystemPlatform } from "@/hooks/use-system";

/** One platform, as the system owner manages it. */
export default function SystemPlatformPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = use(params);
  const platform = useSystemPlatform(slug);
  const detail = platform.data;

  return (
    <>
      <Breadcrumbs items={[{ label: "Platforms", href: "/system" }, { label: detail?.summary.name ?? slug }]} />
      <PageHeader
        title={detail?.summary.name ?? slug}
        description={detail ? `${detail.summary.organisations} organisations · ${detail.summary.members} members · ${detail.summary.organisationUsers} users` : "Loading…"}
      />
      {platform.isError ? <p className="text-sm text-destructive">This platform could not be loaded.</p> : null}
      {detail ? (
        <div className="grid gap-6 lg:grid-cols-2">
          <div className="space-y-6">
            <PlatformServicesCard slug={slug} detail={detail} />
            <PlatformPaymentRatesCard slug={slug} />
          </div>
          <div className="space-y-6">
            <PlatformSignInCard slug={slug} detail={detail} />
            <PlatformMembersCard slug={slug} members={detail.members} />
          </div>
          <div className="lg:col-span-2"><PlatformOrganisationsCard slug={slug} organisations={detail.organisations} /></div>
        </div>
      ) : null}
    </>
  );
}
