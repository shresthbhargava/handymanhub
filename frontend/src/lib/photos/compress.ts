// Photos are shrunk on the phone, before they are stored or sent.

const MAX_SIDE = 1600;
const MAX_BYTES = 2_097_152;
const TYPE = "image/jpeg";
/** Tried in order until the photo fits in MAX_BYTES. */
const QUALITIES = [0.7, 0.6, 0.5, 0.4];

export class PhotoTooLargeError extends Error {
  constructor() {
    super("Photo is too large even at the lowest quality");
    this.name = "PhotoTooLargeError";
  }
}

/** The file isn't a picture this phone can decode, or it couldn't re-encode it. */
export class PhotoUnreadableError extends Error {
  constructor(cause?: unknown) {
    super("Photo could not be read", { cause });
    this.name = "PhotoUnreadableError";
  }
}

/** The size that fits within max × max, in the same ratio. Never larger than the original. */
export function targetSize(width: number, height: number, max = MAX_SIDE): { width: number; height: number } {
  const scale = Math.min(1, max / Math.max(width, height));
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

/**
 * A JPEG of at most 1600 px a side and 2 MiB. Re-encoding through a canvas
 * drops all of the file's metadata, GPS position included.
 */
export async function compressPhoto(file: Blob): Promise<Blob> {
  let bitmap: ImageBitmap;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
  } catch (e) {
    throw new PhotoUnreadableError(e);
  }

  const canvas = document.createElement("canvas");
  try {
    try {
      const { width, height } = targetSize(bitmap.width, bitmap.height);
      canvas.width = width;
      canvas.height = height;
      const context = canvas.getContext("2d");
      if (!context) throw new PhotoUnreadableError();
      // JPEG has no transparency: without this, clear areas come out black.
      context.fillStyle = "#fff";
      context.fillRect(0, 0, width, height);
      context.drawImage(bitmap, 0, 0, width, height);
    } finally {
      // A camera photo is tens of megabytes decoded: free it before encoding.
      bitmap.close();
    }

    for (const quality of QUALITIES) {
      const photo = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, TYPE, quality));
      // null means the browser ran out of memory or refused the canvas.
      if (!photo || photo.type !== TYPE) throw new PhotoUnreadableError();
      if (photo.size <= MAX_BYTES) return photo;
    }
    throw new PhotoTooLargeError();
  } finally {
    // Frees the canvas's memory without waiting for garbage collection.
    canvas.width = 0;
    canvas.height = 0;
  }
}
