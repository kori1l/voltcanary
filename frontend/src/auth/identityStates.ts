import { z } from "zod";

export const UserRoleSchema = z.enum(["USER", "ADMIN", "SUPPORT"]);
export const UserRole = UserRoleSchema.enum;
export type UserRole = z.infer<typeof UserRoleSchema>;

export const UserStatusSchema = z.enum([
  "ACTIVE",
  "DISABLED",
  "LOCKED",
  "PENDING_VERIFICATION",
  "DELETED",
]);
export const UserStatus = UserStatusSchema.enum;
export type UserStatus = z.infer<typeof UserStatusSchema>;

export const IdentitySchema = z.object({
  id: z.string().min(1),
  email: z.string().min(1),
  role: UserRoleSchema,
  status: UserStatusSchema,
  emailVerified: z.boolean(),
});
