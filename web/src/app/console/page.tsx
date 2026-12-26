"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";

/** The console opens on the platform dashboard. */
export default function ConsoleIndexPage() {
  const router = useRouter();
  useEffect(() => {
    router.replace("/console/overview");
  }, [router]);
  return null;
}
