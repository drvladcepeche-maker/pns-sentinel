import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { operatorUiResponse } from "./redirect.ts";

Deno.serve((req: Request) => operatorUiResponse(req.method));
