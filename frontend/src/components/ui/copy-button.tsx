"use client";

import React, { useEffect, useRef, useState } from "react";
import { Check, Copy } from "lucide-react";
import { cn } from "@/lib/utils";

interface CopyButtonProps {
  value: string;
  label?: string;
  ariaLabel?: string;
  className?: string;
  iconOnly?: boolean;
}

export const CopyButton: React.FC<CopyButtonProps> = ({
  value,
  label,
  ariaLabel,
  className,
  iconOnly = false,
}) => {
  const [copied, setCopied] = useState(false);
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, []);

  const handleCopy = async (e: React.MouseEvent) => {
    e.stopPropagation();
    if (!value) return;
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
      if (timerRef.current) clearTimeout(timerRef.current);
      timerRef.current = setTimeout(() => setCopied(false), 1800);
    } catch (err) {
      console.warn("Clipboard write failed:", err);
    }
  };

  return (
    <button
      type="button"
      onClick={(e) => void handleCopy(e)}
      aria-label={ariaLabel || (copied ? "Copied" : `Copy ${label || value.slice(0, 16)}`)}
      title={copied ? "Copied!" : `Copy ${value}`}
      className={cn(
        "inline-flex items-center gap-1 rounded px-1 py-0.5 text-[10px] font-mono text-zinc-400 hover:bg-zinc-800/80 hover:text-zinc-100 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 transition-colors cursor-pointer",
        className
      )}
    >
      {copied ? (
        <Check className="h-3 w-3 text-emerald-400 shrink-0" />
      ) : (
        <Copy className="h-3 w-3 shrink-0" />
      )}
      {!iconOnly && <span>{copied ? "Copied" : label || "Copy"}</span>}
    </button>
  );
};

interface TruncatedMonoIdProps {
  value?: string | null;
  length?: number;
  fallback?: string;
  className?: string;
}

export const TruncatedMonoId: React.FC<TruncatedMonoIdProps> = ({
  value,
  length = 7,
  fallback = "—",
  className,
}) => {
  if (!value || !value.trim()) {
    return <span className={cn("font-mono text-[11px] text-zinc-500", className)}>{fallback}</span>;
  }
  const clean = value.trim();
  const display = clean.length > length ? clean.slice(0, length) : clean;
  return (
    <span className={cn("inline-flex items-center gap-1 font-mono text-[11px] text-zinc-300", className)}>
      <span title={clean} className="tabular-nums">
        {display}
        {clean.length > length ? "…" : ""}
      </span>
      <CopyButton value={clean} iconOnly ariaLabel={`Copy full identifier ${clean}`} />
    </span>
  );
};
