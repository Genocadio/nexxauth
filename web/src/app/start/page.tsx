"use client";

import { useEffect } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { AuthShell } from "@/components/auth/auth-shell";
import { OwnerProgress } from "@/components/setup/journey-progress";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { FormField } from "@/components/shared/form-field";
import { SlugField } from "@/components/shared/slug-field";
import { useIsClient } from "@/hooks/use-is-client";
import { useCreatePlatform, usePlatformLogout } from "@/hooks/use-auth";
import { useForm } from "@/hooks/use-form";
import { createPlatformSchema } from "@/lib/validation";
import { platformsOf } from "@/store/authSlice";
import { selectPlatformSession, useAppSelector } from "@/store/store";

/**
 * Step two after sign-up: create a platform (the account becomes its super
 * user). Also where existing accounts create another platform. An account
 * that neither creates nor joins a platform within an hour of signing up is
 * removed.
 */
export default function StartPage() {
  const session = useAppSelector(selectPlatformSession);
  const mounted = useIsClient();
  const router = useRouter();
  const create = useCreatePlatform();
  const logout = usePlatformLogout();
  const form = useForm(createPlatformSchema, { name: "", slug: "" });

  useEffect(() => {
    if (mounted && !session) router.replace("/login");
  }, [mounted, session, router]);

  if (!mounted || !session) return null;
  const firstPlatform = platformsOf(session).length === 0;

  return (
    <AuthShell
      progress={firstPlatform ? <OwnerProgress current="Platform" /> : undefined}
      title={firstPlatform ? "Create your platform" : "Create another platform"}
      subtitle="Your platform becomes the tenant that owns your organisations. You'll be its super user."
      footer={
        firstPlatform ? (
          <>
            Joining someone else&apos;s platform instead? Open the invitation link you were sent — there&apos;s
            nothing to create.{" "}
            <button
              type="button"
              className="font-medium text-primary hover:underline"
              onClick={() => logout.mutate()}
            >
              Sign out
            </button>
          </>
        ) : (
          <Link href="/console" className="font-medium text-primary hover:underline">
            Back to the console
          </Link>
        )
      }
    >
      <form
        onSubmit={form.handleSubmit((data) =>
          create.mutateAsync({ name: data.name, slug: data.slug?.trim() || undefined }),
        )}
        className="space-y-4"
      >
        <FormField label="Platform name" htmlFor="name" error={form.errors.name} hint="Shown to everyone in your platform">
          <Input
            id="name"
            placeholder="Acme Inc."
            value={form.values.name}
            onChange={(e) => form.setValue("name", e.target.value)}
          />
        </FormField>
        <SlugField
          id="slug"
          label="Platform slug"
          name={form.values.name}
          value={form.values.slug}
          onChange={(v) => form.setValue("slug", v)}
          type="PLATFORM"
          error={form.errors.slug}
          hint="Lowercase letters, digits and hyphens. Derived from the name if omitted — and it can never change."
          placeholder="acme"
        />
        {form.submitError ? (
          <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
            {form.submitError}
          </p>
        ) : null}
        <Button type="submit" className="w-full" disabled={create.isPending}>
          {create.isPending ? <Loader2 className="animate-spin" /> : null}
          Create platform
        </Button>
      </form>
    </AuthShell>
  );
}
