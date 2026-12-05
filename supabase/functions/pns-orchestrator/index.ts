// Backward-compatible endpoint alias. New clients must use /functions/v1/pns-sentinel.
import { createPnsSentinelHandler } from "../_shared/pns/sentinel_handler.ts";

export { createPnsSentinelHandler as createPnsOrchestratorHandler };

if (import.meta.main) Deno.serve(createPnsSentinelHandler);
