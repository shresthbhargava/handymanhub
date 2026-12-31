// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import { BookingPhotos } from "./BookingPhotos";

const booking = (id: number, skillName: string) => ({
  id,
  skillName,
  scheduledDate: "2026-12-20",
  trade: { id: 2, code: "ELEC", nameEn: "Electrician", nameHi: "बिजली मिस्त्री" },
  tasks: [{ id: 5, tradeId: 2, code: "FAN", nameEn: "Fit a fan", nameHi: "पंखा लगाना", difficulty: 3, safetyCritical: false }],
});

const services = vi.hoisted(() => ({
  api: { request: vi.fn() },
  outbox: {
    list: vi.fn(async (): Promise<object[]> => []),
    enqueue: vi.fn(async () => "id"),
    drain: vi.fn(async () => {}),
  },
}));
vi.mock("@/lib/services", () => ({ useServices: () => services }));
vi.mock("@/lib/photos/compress", () => ({
  compressPhoto: vi.fn(async () => new Blob(["x"], { type: "image/jpeg" })),
  PhotoTooLargeError: class extends Error {},
  PhotoUnreadableError: class extends Error {},
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const show = (onDone = vi.fn()) =>
  render(<BookingPhotos ownerUserId={7} onDone={onDone} />, { wrapper: I18nProvider });

describe("photos from a finished job", () => {
  it("asksForTheCustomersPermissionBeforeAnyPhotoAndSendsItWithTheBooking", async () => {
    URL.createObjectURL = vi.fn(() => "blob:1");
    URL.revokeObjectURL = vi.fn();
    services.api.request.mockResolvedValue([booking(41, "Wiring")]);
    const onDone = vi.fn();
    const view = show(onDone);

    fireEvent.click(await screen.findByRole("button", { name: /Wiring/ }));
    fireEvent.click(screen.getByRole("button", { name: /पंखा लगाना/ }));

    const file = view.container.querySelector<HTMLInputElement>('input[type="file"]')!;
    expect(file.disabled).toBe(true);
    fireEvent.click(screen.getByRole("checkbox", { name: hi.jobPhotos.agreed }));
    expect(file.disabled).toBe(false);
    fireEvent.change(file, { target: { files: [new File(["x"], "a.jpg", { type: "image/jpeg" })] } });
    await screen.findByRole("img");
    fireEvent.click(screen.getByRole("button", { name: new RegExp(hi.capture.save) }));

    await waitFor(() => expect(onDone).toHaveBeenCalled());
    expect(services.outbox.enqueue).toHaveBeenCalledWith(
      expect.objectContaining({ ownerUserId: 7, taskId: 5, bookingId: 41, customerAgreedToPhotos: true }),
    );
    expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/me/bookings/attachable", undefined,
      expect.objectContaining({ asUser: 7 }));
  });

  // Saved on the phone but not yet sent: the server still offers it.
  it("leavesOutAJobAlreadyWaitingOnThisPhoneButNotOneThatFailed", async () => {
    services.api.request.mockResolvedValue([booking(41, "Wiring"), booking(42, "Fans")]);
    services.outbox.list.mockResolvedValue([
      { bookingId: 41, stage: "DRAFT_PENDING" },
      { bookingId: 42, stage: "FAILED" },
    ]);
    show();

    expect(await screen.findByRole("button", { name: /Fans/ })).toBeDefined();
    expect(screen.queryByRole("button", { name: /Wiring/ })).toBeNull();
  });

  it("saysWhenNoJobNeedsPhotos", async () => {
    services.api.request.mockResolvedValue([]);
    show();

    expect(await screen.findByText(hi.jobPhotos.empty)).toBeDefined();
  });

  // Not "no jobs", and not "no internet": trying again would change nothing.
  it("saysWhenTheConsentDoesNotCoverBookingPhotos", async () => {
    services.api.request.mockRejectedValue(new ApiError(409, { message: "consentDoesNotCoverBookingPhotos" }));
    show();

    expect((await screen.findByRole("alert")).textContent).toContain(hi.outbox.errors.BOOKING_CONSENT_NOT_COVERED);
    expect(screen.queryByRole("button", { name: new RegExp(hi.jobPhotos.retry) })).toBeNull();
    expect(screen.queryByText(hi.jobPhotos.empty)).toBeNull();
  });

  it("offersTryAgainWithoutANetwork", async () => {
    services.api.request.mockRejectedValueOnce(new TypeError("Failed to fetch")).mockResolvedValue([]);
    show();

    fireEvent.click(await screen.findByRole("button", { name: new RegExp(hi.jobPhotos.retry) }));

    expect(await screen.findByText(hi.jobPhotos.empty)).toBeDefined();
  });
});
