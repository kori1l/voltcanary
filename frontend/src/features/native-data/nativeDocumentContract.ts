export const NATIVE_LANGUAGE_VERSION = "VCL/1";

/** Kinds of documents that the data language describes. */
export const NativeDocumentKind = {
  QUERY: "QUERY",
  COLLECTION: "COLLECTION",
  MUTATION: "MUTATION",
  IMPORT: "IMPORT",
  RULE: "RULE",
} as const;
export type NativeDocumentKind = (typeof NativeDocumentKind)[keyof typeof NativeDocumentKind];
