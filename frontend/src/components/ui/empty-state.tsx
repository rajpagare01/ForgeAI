import React from "react";
import { cn } from "@/lib/utils";
import { Button } from "./button";

export interface EmptyStateProps {
  icon: React.ComponentType<{ className?: string }>;
  title: string;
  description: string;
  actionLabel?: string;
  onAction?: () => void;
  actionHref?: string;
  secondaryAction?: React.ReactNode;
  className?: string;
  compact?: boolean;
}

export const EmptyState: React.FC<EmptyStateProps> = ({
  icon: Icon,
  title,
  description,
  actionLabel,
  onAction,
  secondaryAction,
  className,
  compact = false,
}) => (
  <div
    className={cn(
      "flex flex-col items-center justify-center rounded-lg border border-dashed border-[#26262C] bg-[#0B0B0E]/60 text-center",
      compact ? "px-4 py-7 space-y-2.5" : "px-6 py-12 space-y-3",
      className
    )}
  >
    <div
      className={cn(
        "flex items-center justify-center rounded-lg border border-[#26262C] bg-[#141418] text-zinc-400",
        compact ? "h-9 w-9" : "h-11 w-11"
      )}
    >
      <Icon className={compact ? "h-4 w-4" : "h-5 w-5"} />
    </div>
    <div className="space-y-1 max-w-md">
      <h3 className={cn("font-semibold text-zinc-100", compact ? "text-xs" : "text-sm")}>{title}</h3>
      <p className={cn("text-zinc-400 leading-relaxed", compact ? "text-[11px]" : "text-xs")}>{description}</p>
    </div>
    {(actionLabel && onAction) || secondaryAction ? (
      <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
        {actionLabel && onAction && (
          <Button type="button" size="sm" onClick={onAction} className="h-8 text-xs">
            {actionLabel}
          </Button>
        )}
        {secondaryAction}
      </div>
    ) : null}
  </div>
);
