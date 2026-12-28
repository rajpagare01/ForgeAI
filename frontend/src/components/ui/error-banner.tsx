"use client";

import React from "react";
import { AlertTriangle, RefreshCw, X } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "./button";

export interface ErrorBannerProps {
  message: string;
  title?: string;
  onRetry?: () => void;
  retrying?: boolean;
  onDismiss?: () => void;
  className?: string;
  variant?: "error" | "warning";
}

export const ErrorBanner: React.FC<ErrorBannerProps> = ({
  message,
  title,
  onRetry,
  retrying = false,
  onDismiss,
  className,
  variant = "error",
}) => {
  const isWarning = variant === "warning";
  return (
    <div
      role="alert"
      className={cn(
        "flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 rounded-md border px-3.5 py-2.5 text-xs",
        isWarning
          ? "border-amber-500/35 bg-amber-950/20 text-amber-200"
          : "border-rose-500/35 bg-rose-950/20 text-rose-200",
        className
      )}
    >
      <div className="flex items-start gap-2.5 min-w-0">
        <AlertTriangle
          className={cn(
            "h-4 w-4 shrink-0 mt-0.5",
            isWarning ? "text-amber-400" : "text-rose-400"
          )}
        />
        <div className="min-w-0 space-y-0.5">
          {title && <div className="font-semibold text-[12px] leading-tight">{title}</div>}
          <p className="text-[11px] leading-relaxed break-words opacity-95">{message}</p>
        </div>
      </div>

      <div className="flex items-center gap-1.5 shrink-0 self-end sm:self-center">
        {onRetry && (
          <Button
            type="button"
            variant="outline"
            size="sm"
            disabled={retrying}
            onClick={onRetry}
            className={cn(
              "h-7 px-2.5 text-[11px] gap-1.5",
              isWarning
                ? "border-amber-500/40 bg-amber-950/30 text-amber-100 hover:bg-amber-900/40"
                : "border-rose-500/40 bg-rose-950/30 text-rose-100 hover:bg-rose-900/40"
            )}
          >
            <RefreshCw className={cn("h-3 w-3", retrying && "animate-spin")} />
            {retrying ? "Retrying..." : "Retry"}
          </Button>
        )}
        {onDismiss && (
          <button
            type="button"
            onClick={onDismiss}
            aria-label="Dismiss error"
            className="rounded p-1 opacity-70 hover:opacity-100 hover:bg-white/10 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-300 cursor-pointer"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        )}
      </div>
    </div>
  );
};
