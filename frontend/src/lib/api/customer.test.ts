import { describe, expect, it, vi } from "vitest";
import type { ApiClient } from "./client";
import { customerApi, isPincode, refusalOf, todayInIndia } from "./customer";
import { ApiError } from "./errors";

function setup(answer: unknown = []) {
  const request = vi.fn<(...args: unknown[]) => Promise<unknown>>(async () => answer);
  const api = customerApi({ request } as unknown as ApiClient, 9);
  return { api, request };
}

const asCustomer = { asUser: 9, timeoutMs: 30_000 };

// The exact paths and parameters of the backend's controllers.
describe("customerApi", () => {
  it("readsTheMarketplaceFromTheControllersOwnPaths", async () => {
    const { api, request } = setup({ content: [{ id: 1 }] });

    await api.skills();
    await api.search(3, "462001");
    await api.worker(5);
    await api.rating(5);
    await api.workerSkills(5);
    expect(await api.reviews(5)).toEqual([{ id: 1 }]);
    expect(await api.bookings(41)).toEqual([{ id: 1 }]);

    expect(request.mock.calls).toEqual([
      ["GET", "/api/v1/skills", undefined, asCustomer],
      ["GET", "/api/v1/workers/search?skillId=3&pincode=462001", undefined, asCustomer],
      ["GET", "/api/v1/workers/5", undefined, asCustomer],
      ["GET", "/api/v1/workers/5/rating", undefined, asCustomer],
      ["GET", "/api/v1/workers/5/skills", undefined, asCustomer],
      ["GET", "/api/v1/reviews/worker/5?size=50", undefined, asCustomer],
      ["GET", "/api/v1/bookings/customer/41?size=50", undefined, asCustomer],
    ]);
  });

  // Never a price: the server quotes one from the worker's rate.
  it("readsAndSendsABookingsMessagesOnline", async () => {
    const { api, request } = setup([]);

    await api.messages(12);
    await api.sendMessage(12, "Please bring a ladder");

    expect(request.mock.calls).toEqual([
      ["GET", "/api/v1/bookings/12/messages", undefined, asCustomer],
      ["POST", "/api/v1/bookings/12/messages", { body: "Please bring a ladder" }, asCustomer],
    ]);
  });

  it("booksCancelsAndReviewsWithTheBodiesTheServerReads", async () => {
    const { api, request } = setup({});
    const booking = {
      customerId: 41,
      workerId: 5,
      skillId: 3,
      scheduledDate: "2027-01-20",
      durationDays: 2,
      address: "7 Arera Colony",
      notes: "Two sockets",
    };

    await api.book(booking);
    await api.cancel(12);
    await api.review({ bookingId: 12, rating: 4, comment: "Neat work" });

    expect(request.mock.calls).toEqual([
      ["POST", "/api/v1/bookings", booking, asCustomer],
      ["PATCH", "/api/v1/bookings/12/cancel", undefined, asCustomer],
      ["POST", "/api/v1/reviews", { bookingId: 12, rating: 4, comment: "Neat work" }, asCustomer],
    ]);
  });

  it("escapesWhatItPutsInTheAddress", async () => {
    const { api, request } = setup();
    await api.search(3, "46&x=1");
    expect(request.mock.calls[0][1]).toBe("/api/v1/workers/search?skillId=3&pincode=46%26x%3D1");
  });
});

describe("refusalOf", () => {
  it("namesEachRefusalOnItsOwn", () => {
    expect(refusalOf(new ApiError(404, null))).toBe("gone");
    expect(refusalOf(new ApiError(409, null))).toBe("taken");
    expect(refusalOf(new ApiError(400, null))).toBe("invalid");
    expect(refusalOf(new TypeError("Failed to fetch"))).toBe("offline");
    expect(refusalOf(new ApiError(500, null))).toBe("failed");
    expect(refusalOf(new ApiError(403, null))).toBe("failed");
    expect(refusalOf(new ApiError(401, null))).toBe("failed");
  });
});

describe("isPincode", () => {
  it("takesExactlySixDigits", () => {
    expect(isPincode("462001")).toBe(true);
    for (const no of ["", "46200", "4620011", "46200a", " 462001"]) expect(isPincode(no)).toBe(false);
  });
});

describe("todayInIndia", () => {
  it("isTheDateInIndiaNotInUtc", () => {
    vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-14T19:30:00Z") });
    try {
      expect(todayInIndia()).toBe("2027-01-15");
    } finally {
      vi.useRealTimers();
    }
  });
});
