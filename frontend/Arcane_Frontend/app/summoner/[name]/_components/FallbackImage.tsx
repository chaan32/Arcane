"use client";

import { useEffect, useMemo, useState } from "react";
import Image from "next/image";

const isAllowedImageSrc = (src: string) =>
  src.startsWith("/") ||
  src.startsWith("https://ddragon.leagueoflegends.com/") ||
  src.startsWith("https://raw.communitydragon.org/");

type FallbackImageProps = {
  alt: string;
  className?: string;
  height: number;
  placeholderClassName?: string;
  sizes?: string;
  sources: Array<string | null | undefined>;
  width: number;
};

export function FallbackImage({
  alt,
  className,
  height,
  placeholderClassName,
  sizes,
  sources,
  width,
}: FallbackImageProps) {
  const resolvedSources = useMemo(
    () =>
      Array.from(
        new Set(
          sources.filter(
            (src): src is string =>
              typeof src === "string" && isAllowedImageSrc(src)
          )
        )
      ),
    [sources]
  );
  const sourceKey = resolvedSources.join("|");
  const [sourceIndex, setSourceIndex] = useState(0);

  useEffect(() => {
    setSourceIndex(0);
  }, [sourceKey]);

  const src = resolvedSources[sourceIndex];

  if (!src) {
    return (
      <div
        aria-label={alt}
        className={placeholderClassName ?? className}
        role="img"
        style={{ width, height }}
      />
    );
  }

  return (
    <Image
      alt={alt}
      className={className}
      height={height}
      onError={() => setSourceIndex((currentIndex) => currentIndex + 1)}
      sizes={sizes ?? `${width}px`}
      src={src}
      width={width}
    />
  );
}
