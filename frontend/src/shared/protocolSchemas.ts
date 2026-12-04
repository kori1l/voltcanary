import { z } from "zod";
/** Primitive wire shapes; vocabularies and budgets remain with their owners. */
export const canonicalGuidSchema = z.guid().refine((value) => value === value.toLowerCase());
export const sha256DigestSchema = z.hash("sha256").refine((value) => value === value.toLowerCase());
