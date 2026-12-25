import { afterEach, describe, expect, it, vi } from "vitest";
import { compressPhoto, PhotoTooLargeError, PhotoUnreadableError, targetSize } from "./compress";

const LIMIT = 2_097_152;

/** A browser whose encoder returns `sizeAt(quality)` bytes. */
function fakeBrowser(sizeAt: (quality: number) => number) {
  const bitmap = { width: 4000, height: 3000, close: vi.fn() };
  const qualities: number[] = [];
  const canvas = {
    width: 0,
    height: 0,
    getContext: () => ({ fillRect: vi.fn(), drawImage: vi.fn(), fillStyle: "" }),
    toBlob(done: (blob: Blob) => void, type: string, quality: number) {
      qualities.push(quality);
      done(new Blob([new Uint8Array(sizeAt(quality))], { type }));
    },
  };
  vi.stubGlobal("createImageBitmap", vi.fn(async () => bitmap));
  vi.stubGlobal("document", { createElement: () => canvas });
  return { bitmap, qualities };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("compress", () => {
  it("targetSizeKeepsRatioAndNeverUpscales", () => {
    expect(targetSize(4000, 3000)).toEqual({ width: 1600, height: 1200 });
    expect(targetSize(3000, 4000)).toEqual({ width: 1200, height: 1600 });
    expect(targetSize(800, 600)).toEqual({ width: 800, height: 600 });
  });

  it("lowersTheQualityUntilThePhotoFits", async () => {
    const { bitmap, qualities } = fakeBrowser((q) => (q > 0.5 ? LIMIT + 1 : LIMIT));

    const photo = await compressPhoto(new Blob(["x"]));

    expect(photo.type).toBe("image/jpeg");
    expect(photo.size).toBe(LIMIT);
    expect(qualities).toEqual([0.7, 0.6, 0.5]);
    expect(bitmap.close).toHaveBeenCalled();
  });

  it("refusesAPhotoStillTooLargeAtTheLowestQuality", async () => {
    const { bitmap, qualities } = fakeBrowser(() => LIMIT + 1);

    await expect(compressPhoto(new Blob(["x"]))).rejects.toBeInstanceOf(PhotoTooLargeError);
    expect(qualities).toEqual([0.7, 0.6, 0.5, 0.4]);
    expect(bitmap.close).toHaveBeenCalled();
  });

  it("saysWhenAFileCannotBeDecoded", async () => {
    vi.stubGlobal("createImageBitmap", vi.fn(async () => Promise.reject(new Error("decode"))));

    await expect(compressPhoto(new Blob(["x"]))).rejects.toBeInstanceOf(PhotoUnreadableError);
  });
});
