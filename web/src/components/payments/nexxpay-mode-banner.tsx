import { CreditCard, FlaskConical } from "lucide-react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";

/** Whether Nexxpay is on for this deployment, and whether payments are simulated. */
export function NexxpayModeBanner({ enabled, sandbox, currencies }: { enabled: boolean; sandbox: boolean; currencies: string[] }) {
  if (!enabled) {
    return (
      <Alert>
        <CreditCard className="h-4 w-4" />
        <AlertTitle>Coming soon</AlertTitle>
        <AlertDescription>Nexxpay is not switched on for this deployment yet (NEXXPAY_ENABLED).</AlertDescription>
      </Alert>
    );
  }
  return (
    <Alert>
      <FlaskConical className="h-4 w-4" />
      <AlertTitle>{sandbox ? "Sandbox" : "Live"}</AlertTitle>
      <AlertDescription>
        {sandbox
          ? "Payments are simulated and no money moves. A payer number ending in 0000 is declined, to test failures."
          : "Payments are real."}{" "}
        Currencies: {currencies.join(", ")}.
      </AlertDescription>
    </Alert>
  );
}
