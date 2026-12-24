"use client";

import { useState } from "react";
import Image from "next/image";

type MatchImageProps = {
  alt: string;
  className?: string;
  fallbackSrc?: string | null;
  height: number;
  placeholderClassName?: string;
  sizes?: string;
  src?: string | null;
  width: number;
};

export function MatchImage({
  alt,
  className,
  fallbackSrc,
  height,
  placeholderClassName,
  sizes,
  src,
  width,
}: MatchImageProps) {
  const [failedSrcs, setFailedSrcs] = useState<string[]>([]);
  const currentSrc = [src, fallbackSrc].find(
    (candidate) => candidate && !failedSrcs.includes(candidate)
  );

  if (!currentSrc) {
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
      sizes={sizes ?? `${width}px`}
      onError={() => setFailedSrcs((current) => [...current, currentSrc])}
      src={currentSrc}
      width={width}
    />
  );
}
