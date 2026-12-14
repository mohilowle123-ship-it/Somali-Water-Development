import { assertEquals } from "jsr:@std/assert@1";
import { clientDecision, upstreamPath } from "./index.ts";

Deno.test("web client is accepted without Android version", () => {
  const headers = new Headers({ "x-swd-client-platform": "web" });
  assertEquals(clientDecision(headers).allowed, true);
});

Deno.test("unknown platform is rejected", () => {
  const decision = clientDecision(new Headers());
  assertEquals(decision.allowed, false);
  assertEquals(decision.status, 400);
});

Deno.test("Android 1.9.2 and older are blocked", () => {
  const headers = new Headers({
    "x-swd-client-platform": "android",
    "x-swd-app-id": "com.swd.callerid",
    "x-swd-app-version-code": "12",
  });
  const decision = clientDecision(headers);
  assertEquals(decision.allowed, false);
  assertEquals(decision.status, 426);
  assertEquals(decision.code, "SWD_APP_UPDATE_REQUIRED");
});

Deno.test("Android 1.9.3 is accepted", () => {
  const headers = new Headers({
    "x-swd-client-platform": "android",
    "x-swd-app-id": "com.swd.callerid",
    "x-swd-app-version-code": "13",
  });
  assertEquals(clientDecision(headers).allowed, true);
});


Deno.test("Android 1.9.4 and newer are also accepted", () => {
  const headers = new Headers({
    "x-swd-client-platform": "android",
    "x-swd-app-id": "com.swd.callerid",
    "x-swd-app-version-code": "14",
  });
  assertEquals(clientDecision(headers).allowed, true);
});

Deno.test("wrong Android package is rejected", () => {
  const headers = new Headers({
    "x-swd-client-platform": "android",
    "x-swd-app-id": "com.other.app",
    "x-swd-app-version-code": "14",
  });
  assertEquals(clientDecision(headers).status, 403);
});

Deno.test("only approved upstream route families pass", () => {
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/rest/v1/swd_customers"), "rest/v1/swd_customers");
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/auth/v1/token"), "auth/v1/token");
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/functions/v1/clever-processor"), "functions/v1/clever-processor");
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/functions/v1/other"), null);
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/evil/path"), null);
  assertEquals(upstreamPath("/functions/v1/swd-version-gateway/storage/v1/object"), null);
});
