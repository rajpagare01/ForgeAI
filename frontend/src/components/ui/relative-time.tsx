"use client";

import React from "react";
import { cn } from "@/lib/utils";

export function formatRelativeTime(value?: string | number | Date | null, nowMs = Date.now()): string {
  if (!value) return "Never";
  const ts = value instanceof Date ? value.getTime() : typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ts)) return "Unknown";

  const diffSec = Math.round((nowMs - ts) / 1000);
  if (Math.abs(diffSec) < 45) return "just now";
  const absSec = Math.abs(diffSec);
  const suffix = diffSec >= 0 ? "ago" : "from now";
  if (absSec < 3600) return `${Math.floor(absSec / 60)}m ${suffix}`;
  if (absSec < 86400) return `${Math.floor(absSec / 3600)}h ${suffix}`;
  if (absSec < 86400 * 30) return `${Math.floor(absSec / 86400)}d ${suffix}`;
  return new Date(ts).toLocaleDateString("en-US", {
    month: "short",
    day: "numeric",
    year: new Date(ts).getFullYear() !== new Date(nowMs).getFullYear() ? "numeric" : undefined,
  });
}

export function formatExactTimestamp(value?: string | number | Date | null): string {
  if (!value) return "No timestamp recorded";
  const ts = value instanceof Date ? value.getTime() : typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ts)) return "Invalid timestamp";
  return new Date(ts).toLocaleString("en-US", {
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  });
}

interface RelativeTimeProps {
  value?: string | number | Date | null;
  fallback?: string;
  className?: string;
}

export const RelativeTime: React.FC<RelativeTimeProps> = ({
  value,
  fallback = "—",
  className,
}) => {
  if (!value) {
    return <span className={cn("font-mono text-[11px] text-zinc-500", className)}>{fallback}</span>;
  }
  const ts = value instanceof Date ? value.getTime() : typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ts)) {
    return <span className={cn("font-mono text-[11px] text-zinc-500", className)}>{fallback}</span>;
  }
  const iso = new Date(ts).toISOString();
  const exact = formatExactTimestamp(ts);
  const relative = formatRelativeTime(ts);
  return (
    <time
      dateTime={iso}
      title={exact}
      className={cn("font-mono text-[11px] tabular-nums text-zinc-400 whitespace-nowrap", className)}
      suppressHydrationWarning
    >
      {relative}
    </time>
  );
};
