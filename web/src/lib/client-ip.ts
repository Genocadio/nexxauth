/**
 * Passing each console user's real IP to the server. The console proxies its
 * users' API calls, so without this the server sees only the console's own
 * address for all of them. The IP is taken from the header the console's
 * edge sets (CLIENT_IP_HEADER: e.g. x-real-ip behind nginx, x-forwarded-for
 * on Vercel or behind Caddy, cf-connecting-ip behind Cloudflare) and sent with
 * the secret shared with the server (NEXXAUTH_PROXY_SECRET), which only then
 * believes it. Unset, nothing is sent: a header the browser itself could set
 * must never become the user's IP.
 */

export const CLIENT_IP_HEADER = "x-nexx-client-ip";
export const PROXY_SECRET_HEADER = "x-nexx-proxy-secret";

const IP_LITERAL = /^[0-9a-fA-F:.]{2,45}$/;

type ClientIpEnv = Partial<Record<"CLIENT_IP_HEADER" | "NEXXAUTH_PROXY_SECRET", string>> & Record<string, string | undefined>;

/** The user's IP from the edge's header; for a list (x-forwarded-for), the entry the edge itself added: the last. */
export function clientIpOf(headers: Headers, env: ClientIpEnv = process.env): string | null {
  const source = env.CLIENT_IP_HEADER?.trim().toLowerCase();
  if (!source) return null;
  const value = headers.get(source);
  if (!value) return null;
  const entries = value.split(",").map((e) => e.trim()).filter(Boolean);
  const ip = entries[entries.length - 1];
  return ip && IP_LITERAL.test(ip) ? ip : null;
}

/** The headers that tell the server who the user is; empty unless both settings are there. */
export function clientIpHeaders(headers: Headers, env: ClientIpEnv = process.env): Record<string, string> {
  const secret = env.NEXXAUTH_PROXY_SECRET?.trim();
  const ip = clientIpOf(headers, env);
  return secret && ip ? { [CLIENT_IP_HEADER]: ip, [PROXY_SECRET_HEADER]: secret } : {};
}
