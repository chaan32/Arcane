"use client";

import { Search } from "lucide-react";
import { cn } from "../../lib/utils";

interface SearchButtonProps {
  className?: string;
  onClick?: () => void;
  type?: "button" | "submit";
}

export default function SearchButton({
  className,
  onClick,
  type = "button",
}: SearchButtonProps) {
  return (
    <button
      type={type}
      onClick={onClick}
      aria-label="검색"
      className={cn(
        "flex items-center justify-center bg-primary rounded-md cursor-pointer text-white transition-all hover:bg-primary",
        className
      )}
    >
      <Search className="h-5 w-5" />
    </button>
  );
}
