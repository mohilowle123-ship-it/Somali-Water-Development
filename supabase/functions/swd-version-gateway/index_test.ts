import { assertEquals } from "jsr:@std/assert@1";
import { clientDecision, readPublishableKey, upstreamPath } from "./index.ts";
Deno.test("web remains supported",()=>assertEquals(clientDecision(new Headers({"x-swd-client-platform":"web"})).allowed,true));
Deno.test("old package is rejected",()=>assertEquals(clientDecision(new Headers({"x-swd-client-platform":"android","x-swd-app-id":"com.swd.callerid","x-swd-app-version-code":"15"})).status,403));
Deno.test("new 1.0.0 package is accepted",()=>assertEquals(clientDecision(new Headers({"x-swd-client-platform":"android","x-swd-app-id":"com.swd.somwaterapp","x-swd-app-version-code":"1"})).allowed,true));
Deno.test("unknown platforms are rejected",()=>assertEquals(clientDecision(new Headers()).status,400));
Deno.test("approved routes only",()=>{assertEquals(upstreamPath("/functions/v1/swd-version-gateway/rest/v1/swd_customers"),"rest/v1/swd_customers");assertEquals(upstreamPath("/swd-version-gateway/auth/v1/token"),"auth/v1/token");assertEquals(upstreamPath("/functions/v1/swd-version-gateway/functions/v1/other"),null);});
Deno.test("publishable key secret parsing",()=>{assertEquals(readPublishableKey('{"default":"sb_publishable_example"}'),"sb_publishable_example");assertEquals(readPublishableKey("bad"),undefined);});
