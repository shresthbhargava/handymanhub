type TradePhotoPlateProps = {
  /** Base filename inside /photos/ without extension */
  name: string;
  alt: string;
  width: number;
  height: number;
  className?: string;
  imgClassName?: string;
  priority?: boolean;
  duotone?: boolean;
  sizes?: string;
};

/**
 * Static-export-friendly editorial photo plate serving AVIF with WebP fallback.
 * Uses native <picture> + explicit intrinsic dimensions so CLS stays ~0 and
 * `next/image` runtime overhead stays zero on marketing pages.
 */
export function TradePhotoPlate({
  name,
  alt,
  width,
  height,
  className = "",
  imgClassName = "",
  priority = false,
  duotone = false,
  sizes,
}: TradePhotoPlateProps) {
  return (
    <div
      className={`relative overflow-hidden ${duotone ? "site-photo-duotone" : "bg-foot/10"} ${className}`.trim()}
    >
      <picture className="block h-full w-full">
        <source srcSet={`/photos/${name}.avif`} type="image/avif" sizes={sizes} />
        <source srcSet={`/photos/${name}.webp`} type="image/webp" sizes={sizes} />
        <img
          src={`/photos/${name}.webp`}
          alt={alt}
          width={width}
          height={height}
          loading={priority ? "eager" : "lazy"}
          decoding={priority ? "sync" : "async"}
          fetchPriority={priority ? "high" : "auto"}
          className={`h-full w-full object-cover ${duotone ? "" : "site-photo"} ${imgClassName}`.trim()}
        />
      </picture>
    </div>
  );
}

