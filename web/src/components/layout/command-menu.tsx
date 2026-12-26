"use client";

import { useMemo, useState } from "react";
import { Bell, Building2, CornerDownLeft, CreditCard, Search } from "lucide-react";
import { usePathname, useRouter } from "next/navigation";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { CONSOLE_NAV } from "@/components/layout/nav-items";
import { useOrganisations } from "@/hooks/queries";
import { orgSlugOfPath, searchConsole, type SearchItem } from "@/lib/console-search";
import { cn } from "@/lib/utils";

/** Platform service pages, reached from Platform services rather than the sidebar. */
const PLATFORM_SERVICE_PAGES = [
  { href: "/console/services/nexxnotify", label: "Platform services › NexxNotify", icon: Bell },
  { href: "/console/services/nexxpay", label: "Platform services › NexxPay", icon: CreditCard },
];

type Command = SearchItem;

interface CommandMenuProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/** ⌘K: jump to any console page, organisation or page inside one by typing part of its name. */
export function CommandMenu({ open, onOpenChange }: CommandMenuProps) {
  const router = useRouter();
  const organisations = useOrganisations();
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState(0);

  const pathname = usePathname();
  const fixed = useMemo<Command[]>(() => {
    const pages = [...CONSOLE_NAV, ...PLATFORM_SERVICE_PAGES].map((item) => ({
      id: item.href,
      group: "Console",
      label: item.label,
      icon: item.icon,
      href: item.href,
    }));
    const orgs = (organisations.data ?? []).map((org) => ({
      id: `org-${org.id}`,
      group: "Organisations",
      label: org.name,
      meta: org.slug,
      icon: Building2,
      href: `/console/organisations/${org.slug}`,
    }));
    return [...pages, ...orgs];
  }, [organisations.data]);

  const matches = searchConsole(fixed, organisations.data ?? [], orgSlugOfPath(pathname), query);
  const current = Math.min(selected, Math.max(matches.length - 1, 0));

  const close = (next: boolean) => {
    onOpenChange(next);
    if (!next) {
      setQuery("");
      setSelected(0);
    }
  };
  const run = (command: Command | undefined) => {
    if (!command) return;
    close(false);
    router.push(command.href);
  };
  const onKeyDown = (event: React.KeyboardEvent) => {
    if (event.key === "ArrowDown") setSelected((i) => Math.min(i + 1, matches.length - 1));
    else if (event.key === "ArrowUp") setSelected((i) => Math.max(i - 1, 0));
    else if (event.key === "Enter") run(matches[current]);
    else return;
    event.preventDefault();
  };

  return (
    <Dialog open={open} onOpenChange={close}>
      <DialogContent showCloseButton={false} className="gap-0 overflow-hidden p-0 sm:max-w-lg">
        <DialogTitle className="sr-only">Search the console</DialogTitle>
        <DialogDescription className="sr-only">Type to find a page or organisation, then press Enter.</DialogDescription>
        <div className="flex items-center gap-2 border-b px-3">
          <Search className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
          <input
            autoFocus
            value={query}
            onChange={(event) => {
              setQuery(event.target.value);
              setSelected(0);
            }}
            onKeyDown={onKeyDown}
            placeholder="Search pages and organisations…"
            aria-label="Search pages and organisations"
            className="h-12 flex-1 bg-transparent text-sm outline-none placeholder:text-muted-foreground"
          />
          <kbd className="rounded border bg-muted px-1.5 py-0.5 font-mono text-[11px] text-muted-foreground">esc</kbd>
        </div>
        <ul role="listbox" className="max-h-80 overflow-y-auto p-1.5">
          {matches.length === 0 ? (
            <li className="px-3 py-6 text-center text-[13px] text-muted-foreground">No results for “{query}”</li>
          ) : (
            matches.map((command, index) => (
              <CommandRow
                key={command.id}
                command={command}
                showGroup={index === 0 || matches[index - 1].group !== command.group}
                active={index === current}
                onHover={() => setSelected(index)}
                onRun={() => run(command)}
              />
            ))
          )}
        </ul>
      </DialogContent>
    </Dialog>
  );
}

function CommandRow({
  command,
  showGroup,
  active,
  onHover,
  onRun,
}: {
  command: Command;
  showGroup: boolean;
  active: boolean;
  onHover: () => void;
  onRun: () => void;
}) {
  const Icon = command.icon;
  return (
    <>
      {showGroup ? (
        <li className="px-2.5 pb-1 pt-2 text-[11px] font-medium text-muted-foreground">{command.group}</li>
      ) : null}
      <li
        role="option"
        aria-selected={active}
        onMouseEnter={onHover}
        onClick={onRun}
        className={cn(
          "flex cursor-pointer items-center gap-2.5 rounded-md px-2.5 py-2 text-[13px]",
          active ? "bg-accent text-foreground" : "text-muted-foreground",
        )}
      >
        <Icon className="size-4 shrink-0" aria-hidden="true" />
        <span className="min-w-0 flex-1 truncate font-medium text-foreground">{command.label}</span>
        {command.meta ? <span className="font-mono text-[11px]">{command.meta}</span> : null}
        {active ? <CornerDownLeft className="size-3.5 shrink-0" aria-hidden="true" /> : null}
      </li>
    </>
  );
}
