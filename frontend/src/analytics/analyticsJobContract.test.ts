import { afterEach, describe, expect, it, vi } from "vitest";
import { ZodError } from "zod";
import { getAnalyticsJob, getAnalyticsJobs } from "./analyticsApi";

afterEach(() => vi.unstubAllGlobals());

const job = {
  id: "job-1",
  deviceId: "device-1",
  jobType: "RECALCULATION",
  status: "RUNNING",
  createdAt: "2026-11-29T10:00:00Z",
  startedAt: null,
  completedAt: null,
  errorMessage: null,
};

describe("analytics job wire contract", () => {
  it("accepts the current serialized job status and type", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(JSON.stringify(job))));
    await expect(getAnalyticsJob("device-1", "job-1")).resolves.toEqual(job);
  });

  it.each([{ status: "RUNING" }, { jobType: "RECALCULATE" }])(
    "rejects unsupported job values in a single read: %j",
    async (invalid) => {
      vi.stubGlobal(
        "fetch",
        vi.fn().mockResolvedValue(new Response(JSON.stringify({ ...job, ...invalid }))),
      );
      await expect(getAnalyticsJob("device-1", "job-1")).rejects.toBeInstanceOf(ZodError);
    },
  );

  it("validates list items through the same boundary", async () => {
    vi.stubGlobal(
      "fetch",
      vi
        .fn()
        .mockResolvedValue(new Response(JSON.stringify([{ ...job, status: "UNKNOWN_JOB_STATE" }]))),
    );
    await expect(getAnalyticsJobs("device-1")).rejects.toBeInstanceOf(ZodError);
  });
});
