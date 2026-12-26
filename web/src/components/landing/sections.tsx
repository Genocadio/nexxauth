import { ArrowRight, Bell, Building2, CreditCard, KeyRound, Layers, LockKeyhole, ShieldCheck, Users } from "lucide-react";
import Link from "next/link";
import { NexxBrand, NexxLogo } from "@/components/shared/nexx-logo";
import { cn } from "@/lib/utils";
import { Band, BandLink, Eyebrow, TONE } from "./band";

export function Hero() {
  return (
    <Band tone="black">
      <header className="flex items-center justify-between py-6">
        <Link href="/" aria-label="Nexx home">
          <NexxBrand size={30} byline />
        </Link>
        <nav className="flex items-center gap-2">
          <Link href="/login" className="hidden px-3 text-[14px] text-white/70 hover:text-white sm:inline">
            Sign in
          </Link>
          <BandLink tone="black" href="/register">Create platform</BandLink>
        </nav>
      </header>
      <div className="flex flex-col items-center gap-8 pb-24 pt-16 text-center sm:pt-24">
        <NexxLogo size={88} />
        <h1 className="max-w-4xl text-balance text-[40px] font-semibold leading-[1.08] tracking-[-1.2px] sm:text-[64px]">
          Sign-in, messaging and payments for every organisation you serve
        </h1>
        <p className="max-w-2xl text-pretty text-[17px] leading-7 text-white/60">
          Nexx is the console for Nexxserve&apos;s services. Create a platform, add your organisations, and give each
          one its own users, notifications and payments, kept apart from the others.
        </p>
        <div className="flex w-full flex-col justify-center gap-3 sm:w-auto sm:flex-row">
          <BandLink tone="black" href="/register">
            Get started <ArrowRight className="size-4" aria-hidden="true" />
          </BandLink>
          <BandLink tone="black" href="/login" outline>
            Sign in
          </BandLink>
        </div>
      </div>
    </Band>
  );
}

const SERVICES = [
  { icon: ShieldCheck, name: "NexxAuth", text: "Users, roles, sessions and signing keys for each organisation, with its own sign-in rules." },
  { icon: Bell, name: "NexxNotify", text: "Verification codes and messages by email, SMS, WhatsApp and push, with delivery tracking." },
  { icon: CreditCard, name: "NexxPay", text: "Mobile money and card payments, through Nexxserve or the organisation's own provider keys." },
];

export function Services() {
  return (
    <Band tone="white" className="py-24">
      <Eyebrow tone="white">Services</Eyebrow>
      <h2 className="mt-3 max-w-2xl text-[32px] font-semibold leading-tight tracking-[-0.6px]">
        Three services, one console
      </h2>
      <div className="mt-12 grid gap-px overflow-hidden rounded-xl border border-black/10 bg-black/10 md:grid-cols-3">
        {SERVICES.map(({ icon: Icon, name, text }) => (
          <div key={name} className="flex flex-col gap-4 bg-white p-7">
            <span className="flex size-10 items-center justify-center rounded-lg bg-black text-white">
              <Icon className="size-5" aria-hidden="true" />
            </span>
            <h3 className="text-[18px] font-semibold">{name}</h3>
            <p className="text-[14px] leading-6 text-black/60">{text}</p>
          </div>
        ))}
      </div>
    </Band>
  );
}

const LEVELS = [
  { icon: Layers, title: "Your platform", text: "Your account and team. Choose which services your organisations may use." },
  { icon: Building2, title: "Organisations", text: "Each customer or product you serve, with its own users, keys and settings." },
  { icon: KeyRound, title: "Services per organisation", text: "Turn on NexxAuth, NexxNotify and NexxPay, and connect its apps as clients." },
];

export function HowItsOrganised() {
  return (
    <Band tone="black" className="py-24">
      <Eyebrow tone="black">How it&apos;s organised</Eyebrow>
      <h2 className="mt-3 max-w-2xl text-[32px] font-semibold leading-tight tracking-[-0.6px]">
        Platform, then organisations, then services
      </h2>
      <ol className="mt-12 grid gap-8 md:grid-cols-3">
        {LEVELS.map(({ icon: Icon, title, text }, index) => (
          <li key={title} className={cn("flex flex-col gap-3 border-t pt-6", TONE.black.border)}>
            <span className="font-mono text-[12px] text-white/50">0{index + 1}</span>
            <Icon className="size-5" aria-hidden="true" />
            <h3 className="text-[18px] font-semibold">{title}</h3>
            <p className="text-[14px] leading-6 text-white/60">{text}</p>
          </li>
        ))}
      </ol>
    </Band>
  );
}

const SAFEGUARDS = [
  { icon: Building2, title: "Organisations kept apart", text: "Users, keys and settings never cross from one organisation to another." },
  { icon: Users, title: "Roles for your team", text: "Super users manage; read-only members can look without changing anything." },
  { icon: KeyRound, title: "Each organisation signs its own tokens", text: "Its own keys, rotated and revoked from the console." },
  { icon: LockKeyhole, title: "Secure defaults", text: "Password policies, session limits, rate limiting and an audit log." },
];

export function Safeguards() {
  return (
    <Band tone="white" className="py-24">
      <Eyebrow tone="white">Built in</Eyebrow>
      <h2 className="mt-3 max-w-2xl text-[32px] font-semibold leading-tight tracking-[-0.6px]">Secure from the first sign-in</h2>
      <div className="mt-12 grid gap-10 sm:grid-cols-2 lg:grid-cols-4">
        {SAFEGUARDS.map(({ icon: Icon, title, text }) => (
          <div key={title} className="flex flex-col gap-3">
            <Icon className="size-5" aria-hidden="true" />
            <h3 className="text-[15px] font-semibold">{title}</h3>
            <p className="text-[14px] leading-6 text-black/60">{text}</p>
          </div>
        ))}
      </div>
    </Band>
  );
}

export function FinalCall() {
  return (
    <Band tone="black" className="py-24">
      <div className="flex flex-col items-center gap-6 text-center">
        <NexxLogo size={56} />
        <h2 className="max-w-xl text-[32px] font-semibold leading-tight tracking-[-0.6px]">
          Set up your platform in minutes
        </h2>
        <p className="max-w-lg text-[15px] text-white/60">
          Create an account, name your platform, choose its services and set up your first organisation.
        </p>
        <BandLink tone="black" href="/register">
          Create platform <ArrowRight className="size-4" aria-hidden="true" />
        </BandLink>
      </div>
    </Band>
  );
}

export function Footer() {
  return (
    <footer className="bg-white text-black">
      <div className="mx-auto flex w-full max-w-6xl flex-col items-center justify-between gap-4 border-t border-black/10 px-4 py-8 sm:flex-row sm:px-6">
        <NexxBrand byline />
        <nav className="flex items-center gap-5 text-[13px] text-black/60">
          <Link href="/login" className="hover:text-black">Sign in</Link>
          <Link href="/register" className="hover:text-black">Create platform</Link>
        </nav>
        <p className="text-[12px] text-black/50">© {new Date().getFullYear()} Nexxserve</p>
      </div>
    </footer>
  );
}
