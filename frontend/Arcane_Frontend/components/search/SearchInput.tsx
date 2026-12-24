"use client";

import SearchButton from "../common/SearchButton";
import { DownArrow } from "../icons/DownArrow";
import { cn } from "@/lib/utils";

interface SearchInputProps {
  value: string;
  onChange: (e: React.ChangeEvent<HTMLInputElement>) => void;
  onFocus: () => void;
  onBlur: () => void;
  variant?: "hero" | "nav";
}

export default function SearchInput({
  value,
  onChange,
  onFocus,
  onBlur,
  variant = "hero",
}: SearchInputProps) {
  const isNav = variant === "nav";

  return (
    <div
      className={cn(
        "flex w-full items-center overflow-hidden rounded-lg bg-white text-ink focus-within:ring-2 focus-within:ring-mint",
        isNav ? "h-10" : "h-14 lg:h-16"
      )}
    >
      <div
        className={cn(
          "flex h-full flex-col items-start justify-center border-none",
          isNav
            ? "px-4 py-1"
            : "py-2 pl-5 pr-4"
        )}
      >
        <span
          className={cn(
            "font-bold text-muted",
            isNav ? "text-[10px] leading-3" : "text-xs"
          )}
        >
          서버
        </span>
        <div
          className={cn(
            "flex items-center",
            "gap-2"
          )}
        >
          <span
            className={cn(
              "font-bold text-ink",
              isNav ? "text-sm leading-4" : "text-base"
            )}
          >
            KR
          </span>
          <DownArrow
            className={cn(
              "text-muted",
              "h-3.5 w-3.5"
            )}
          />
        </div>
      </div>

      <div
        className={cn(
          "flex h-full min-w-0 flex-1 items-center",
          isNav ? "py-1 pr-1" : "py-2 pr-2"
        )}
      >
        <span
          className={cn(
            "w-px bg-line",
            isNav ? "mr-3 h-6" : "mr-4 h-8"
          )}
        />
        <input
          type="text"
          value={value}
          onChange={onChange}
          onFocus={onFocus}
          onBlur={onBlur}
          placeholder="소환사명#태그"
          aria-label="소환사 검색"
          className={cn(
            "min-w-0 flex-1 bg-transparent font-bold text-ink outline-none placeholder:text-faint",
            isNav ? "text-sm leading-4" : "text-base"
          )}
        />
        <SearchButton
          type="submit"
          className={cn(
            isNav ? "h-8 w-8" : "h-10 w-10 lg:h-12 lg:w-12"
          )}
        />
      </div>
    </div>
  );
}
