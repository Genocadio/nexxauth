import { describe, expect, it } from "vitest";
import { resolveBackendOrigin } from "@/lib/backend-origin";

describe("resolveBackendOrigin", () => {
  it("uses BACKEND_URL when it is the only one set, as on Vercel", () => {
    expect(resolveBackendOrigin({ BACKEND_URL: "https://api.example/" })).toBe("https://api.example");
  });

  it("prefers the internal API_SERVER_URL, as in Docker", () => {
    expect(resolveBackendOrigin({ API_SERVER_URL: "http://backend:8080", BACKEND_URL: "https://api.example" }))
      .toBe("http://backend:8080");
  });

  it("falls back to the local backend", () => {
    expect(resolveBackendOrigin({})).toBe("http://localhost:8080");
  });
});
