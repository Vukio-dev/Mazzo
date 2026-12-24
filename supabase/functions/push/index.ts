import { push } from "./push.ts";

Deno.serve((request) => push(request, (name) => Deno.env.get(name)));
