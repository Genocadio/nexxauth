"use client";

import { motion } from "framer-motion";
import { ArrowRight, Building2, KeyRound, ShieldCheck, Users } from "lucide-react";
import Link from "next/link";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";

const container = {
  hidden: {},
  show: { transition: { staggerChildren: 0.08 } },
};

const item = {
  hidden: { opacity: 0, y: 20 },
  show: { opacity: 1, y: 0, transition: { duration: 0.5, ease: "easeOut" as const } },
};

const FEATURES = [
  {
    icon: Building2,
    title: "Multi-tenant architecture",
    description:
      "Manage multiple tenants from one platform with isolated configuration, policies, and access controls.",
    color: "from-blue-500/10 to-indigo-500/10 text-blue-600 dark:text-blue-400",
  },
  {
    icon: Users,
    title: "Role-based access control",
    description:
      "Define roles and permissions per tenant to control who can access users, settings, and sensitive operations.",
    color: "from-emerald-500/10 to-teal-500/10 text-emerald-600 dark:text-emerald-400",
  },
  {
    icon: KeyRound,
    title: "Tenant-owned signing keys",
    description:
      "Each tenant signs tokens with its own keys, with built-in rotation and controlled lifecycle management.",
    color: "from-amber-500/10 to-orange-500/10 text-amber-600 dark:text-amber-400",
  },
  {
    icon: ShieldCheck,
    title: "Security built in",
    description:
      "Password policies, session controls, refresh-token protection, rate limiting, and audit visibility by default.",
    color: "from-violet-500/10 to-purple-500/10 text-violet-600 dark:text-violet-400",
  },
];

const SERVICES = [
  {
    name: "Nexxauth",
    status: "Active",
    desc: "Identity and access management for tenant users, roles, sessions, and authentication policies.",
  },
  {
    name: "Nexxnotify",
    status: "Coming soon",
    desc: "Notification delivery for OTPs, transactional messages, and product events across channels.",
  },
  {
    name: "Nexxpay",
    status: "Coming soon",
    desc: "Payment and billing capabilities designed to integrate with your tenant workflows.",
  },
];

export default function HomePage() {
  return (
    <div className="relative min-h-dvh overflow-hidden bg-background">
      <div aria-hidden className="pointer-events-none absolute inset-0 bg-grid opacity-40" />
      <div
        aria-hidden
        className="pointer-events-none absolute -top-40 left-1/2 h-[500px] w-[800px] -translate-x-1/2 rounded-full bg-[radial-gradient(ellipse_at_center,color-mix(in_oklab,var(--primary)_18%,transparent),transparent_70%)] blur-3xl"
      />
      <div
        aria-hidden
        className="pointer-events-none absolute -bottom-40 -right-40 h-[400px] w-[400px] rounded-full bg-[radial-gradient(ellipse_at_center,color-mix(in_oklab,var(--chart-2)_12%,transparent),transparent_70%)] blur-3xl"
      />

      <header className="relative mx-auto flex w-full max-w-6xl items-center justify-between px-4 py-6 sm:px-6">
        <div className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-primary text-primary-foreground shadow-lg shadow-primary/25">
            <ShieldCheck className="h-5 w-5" />
          </div>
          <div>
            <span className="block text-lg font-semibold tracking-tight leading-none">Nexx</span>
            <span className="block text-[11px] text-muted-foreground">by Nexxserve</span>
          </div>
        </div>
        <div className="flex items-center gap-2">
          <Button variant="ghost" asChild>
            <Link href="/login">Sign in</Link>
          </Button>
          <Button asChild className="shadow-md shadow-primary/10">
            <Link href="/register">Create platform</Link>
          </Button>
        </div>
      </header>

      <motion.main
        variants={container}
        initial="hidden"
        animate="show"
        className="relative mx-auto flex w-full max-w-6xl flex-col items-center px-4 pb-24 pt-16 sm:px-6 sm:pt-24"
      >
        <motion.div
          variants={item}
          className="mb-8 flex items-center gap-2 rounded-full border bg-secondary/50 px-4 py-1.5 text-xs font-medium text-secondary-foreground backdrop-blur-sm"
        >
          <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-primary" />
          The control plane for Nexxserve products
        </motion.div>

        <motion.h1
          variants={item}
          className="max-w-4xl text-center text-4xl font-semibold leading-[1.1] tracking-tight sm:text-6xl"
        >
          One platform to manage tenants, access, and{" "}
          <span className="text-muted-foreground">product services</span>
        </motion.h1>

        <motion.p
          variants={item}
          className="mt-6 max-w-2xl text-center text-lg leading-relaxed text-muted-foreground"
        >
          Nexx gives teams a secure, unified workspace to operate tenant environments and configure Nexxserve services with confidence.
        </motion.p>

        <motion.div variants={item} className="mt-10 flex flex-col items-center gap-3 sm:flex-row">
          <Button size="lg" asChild className="w-full shadow-lg shadow-primary/20 sm:w-auto">
            <Link href="/register">
              Get started
              <ArrowRight className="transition-transform group-hover:translate-x-0.5" />
            </Link>
          </Button>
          <Button size="lg" variant="outline" asChild className="w-full sm:w-auto">
            <Link href="/login">Sign in</Link>
          </Button>
        </motion.div>

        <motion.div variants={item} className="mt-24 grid w-full gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {FEATURES.map((feature) => {
            const Icon = feature.icon;
            return (
              <motion.div key={feature.title} variants={item} whileHover={{ y: -4, transition: { duration: 0.2 } }}>
                <Card className="h-full transition-shadow hover:shadow-xl hover:shadow-primary/5">
                  <CardContent className="p-5">
                    <div className={`mb-3 flex h-10 w-10 items-center justify-center rounded-xl bg-gradient-to-br ${feature.color}`}>
                      <Icon className="h-5 w-5" />
                    </div>
                    <h3 className="text-sm font-semibold leading-snug">{feature.title}</h3>
                    <p className="mt-2 text-sm leading-relaxed text-muted-foreground">{feature.description}</p>
                  </CardContent>
                </Card>
              </motion.div>
            );
          })}
        </motion.div>

        <motion.div variants={item} className="mt-20 w-full">
          <div className="mb-6 text-center">
            <p className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">Services</p>
            <h2 className="mt-2 text-2xl font-semibold tracking-tight">Built for modern product teams</h2>
            <p className="mt-2 text-sm text-muted-foreground">
              Start with authentication today and expand as more Nexxserve services become available.
            </p>
          </div>
          <div className="grid gap-4 sm:grid-cols-3">
            {SERVICES.map((svc) => (
              <Card key={svc.name} className="h-full">
                <CardContent className="p-5">
                  <div className="mb-3 flex items-center justify-between gap-2">
                    <h3 className="text-sm font-semibold">{svc.name}</h3>
                    <span
                      className={`rounded-full px-2 py-0.5 text-[10px] font-medium ${
                        svc.status === "Active" ? "bg-primary/10 text-primary" : "bg-muted text-muted-foreground"
                      }`}
                    >
                      {svc.status}
                    </span>
                  </div>
                  <p className="text-sm leading-relaxed text-muted-foreground">{svc.desc}</p>
                </CardContent>
              </Card>
            ))}
          </div>
        </motion.div>

        <motion.div
          variants={item}
          className="mt-16 flex flex-wrap items-center justify-center gap-6 text-sm text-muted-foreground"
        >
          <span className="flex items-center gap-2">
            <ShieldCheck className="h-4 w-4 text-primary" />
            Secure by design
          </span>
          <span className="hidden h-4 w-px bg-border sm:block" />
          <span className="flex items-center gap-2">
            <KeyRound className="h-4 w-4 text-primary" />
            Tenant isolation
          </span>
          <span className="hidden h-4 w-px bg-border sm:block" />
          <span className="flex items-center gap-2">
            <Users className="h-4 w-4 text-primary" />
            Built for teams
          </span>
        </motion.div>
      </motion.main>

      <footer className="relative border-t bg-background/80 backdrop-blur-sm">
        <div className="mx-auto flex w-full max-w-6xl flex-col items-center justify-between gap-4 px-4 py-8 sm:flex-row sm:px-6">
          <div className="flex items-center gap-2 text-sm text-muted-foreground">
            <div className="flex h-6 w-6 items-center justify-center rounded-md bg-primary/10 text-primary">
              <ShieldCheck className="h-3.5 w-3.5" />
            </div>
            <span className="font-medium text-foreground">Nexx</span>
            <span className="text-muted-foreground">by Nexxserve</span>
          </div>
          <div className="flex items-center gap-4 text-xs text-muted-foreground">
            <Link href="/login" className="hover:text-foreground transition-colors">Sign in</Link>
            <Link href="/register" className="hover:text-foreground transition-colors">Create platform</Link>
          </div>
          <p className="text-xs text-muted-foreground">© {new Date().getFullYear()} Nexxserve. All rights reserved.</p>
        </div>
      </footer>
    </div>
  );
}
