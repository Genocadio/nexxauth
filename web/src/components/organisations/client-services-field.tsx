"use client";

import { FormField } from "@/components/shared/form-field";
import { Checkbox } from "@/components/ui/checkbox";
import { CLIENT_SERVICE_META, type ClientService } from "@/types/enums";

interface ClientServicesFieldProps {
  /** What the client's type may hold; empty for browser and app clients. */
  allowed: ClientService[];
  value: ClientService[];
  onChange: (services: ClientService[]) => void;
  error?: string;
}

/**
 * The organisation APIs a SERVER client may call with its token. Browser and app
 * clients ship their token to every user, so they can never hold any.
 */
export function ClientServicesField({ allowed, value, onChange, error }: ClientServicesFieldProps) {
  if (allowed.length === 0) {
    return (
      <FormField label="Services">
        <p className="text-[13px] text-muted-foreground">
          None: this client reaches end-user sign-in only. Anything else goes through your backend with a server client.
        </p>
      </FormField>
    );
  }

  const toggle = (service: ClientService, on: boolean) =>
    onChange(on ? [...value, service] : value.filter((s) => s !== service));

  return (
    <FormField label="Services" hint="Organisation APIs this client may call with its token." error={error}>
      <div className="space-y-2 rounded-md border p-3">
        {allowed.map((service) => {
          const id = `client-service-${service}`;
          return (
            <label key={service} htmlFor={id} className="flex cursor-pointer items-start gap-2.5">
              <Checkbox
                id={id}
                checked={value.includes(service)}
                onCheckedChange={(checked) => toggle(service, checked === true)}
                className="mt-0.5"
              />
              <span>
                <span className="block text-sm font-medium">{CLIENT_SERVICE_META[service].label}</span>
                <span className="block text-xs text-muted-foreground">{CLIENT_SERVICE_META[service].description}</span>
              </span>
            </label>
          );
        })}
      </div>
    </FormField>
  );
}
