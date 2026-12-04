import { createPnsSentinelHandler } from "../_shared/pns/sentinel_handler.ts";

export { createPnsSentinelHandler };

if (import.meta.main) Deno.serve(createPnsSentinelHandler);
