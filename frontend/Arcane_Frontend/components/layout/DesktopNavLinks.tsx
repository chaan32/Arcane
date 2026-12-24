"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";

const NAV_ITEMS = [
  { id: 1, label: "챔피언 분석", href: "/champions", variant: "default" },
  { id: 2, label: "소환사 랭킹", href: "/ranking", variant: "default" },
  { id: 3, label: "공략", href: "/guides", variant: "default" },
  { id: 4, label: "패치노트", href: "/patch-notes", variant: "default" },
];

export const DesktopNavLinks = () => {
  const pathname = usePathname();

  return (
    <nav className="hidden shrink-0 items-center gap-7 lg:flex">
      {NAV_ITEMS.map((item) => (
        <Link
          key={item.id}
          href={item.href}
          aria-current={pathname.startsWith(item.href) ? "page" : undefined}
          className="flex h-16 items-center whitespace-nowrap border-b-2 border-transparent pt-0.5 text-sm font-semibold text-white/75 transition-colors hover:text-white aria-[current=page]:border-mint aria-[current=page]:text-white"
        >
          {item.label}
        </Link>
      ))}
    </nav>
  );
};
