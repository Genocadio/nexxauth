import { FinalCall, Footer, Hero, HowItsOrganised, Safeguards, Services } from "@/components/landing/sections";

/** The public landing page: black and white bands, the emblem white on black and black on white. */
export default function HomePage() {
  return (
    <main className="min-h-dvh">
      <Hero />
      <Services />
      <HowItsOrganised />
      <Safeguards />
      <FinalCall />
      <Footer />
    </main>
  );
}
