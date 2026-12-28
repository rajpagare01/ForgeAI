import React from "react";
import { cn } from "@/lib/utils";

export const Skeleton: React.FC<React.HTMLAttributes<HTMLDivElement>> = ({
  className,
  ...props
}) => (
  <div
    aria-hidden="true"
    className={cn("animate-pulse rounded-md bg-zinc-800/55", className)}
    {...props}
  />
);

export const KpiGridSkeleton: React.FC<{ count?: number; className?: string }> = ({
  count = 4,
  className,
}) => (
  <div
    className={cn("grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3", className)}
    aria-busy="true"
    aria-label="Loading metrics"
  >
    {Array.from({ length: count }).map((_, idx) => (
      <div
        key={idx}
        className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-4 space-y-2.5"
      >
        <div className="flex items-center justify-between">
          <Skeleton className="h-3 w-24" />
          <Skeleton className="h-3.5 w-3.5 rounded" />
        </div>
        <Skeleton className="h-7 w-16" />
        <Skeleton className="h-2.5 w-32" />
        <div className="border-t border-[#1C1C21] pt-2">
          <Skeleton className="h-2.5 w-20" />
        </div>
      </div>
    ))}
  </div>
);

export const TableSkeleton: React.FC<{ rows?: number; cols?: number; className?: string }> = ({
  rows = 5,
  cols = 5,
  className,
}) => (
  <div
    className={cn("rounded-lg border border-[#1C1C21] bg-[#0E0E11] overflow-hidden", className)}
    aria-busy="true"
    aria-label="Loading table rows"
  >
    <div className="border-b border-[#1C1C21] bg-[#0B0B0E] px-3 py-2.5 flex gap-4">
      {Array.from({ length: cols }).map((_, idx) => (
        <Skeleton key={idx} className="h-2.5 flex-1 max-w-[120px]" />
      ))}
    </div>
    <div className="divide-y divide-[#18181C]">
      {Array.from({ length: rows }).map((_, rIdx) => (
        <div key={rIdx} className="px-3 py-3 flex items-center gap-4">
          {Array.from({ length: cols }).map((_, cIdx) => (
            <Skeleton
              key={cIdx}
              className={cn("h-3 flex-1", cIdx === 0 ? "max-w-[180px]" : "max-w-[110px]")}
            />
          ))}
        </div>
      ))}
    </div>
  </div>
);

export const CardListSkeleton: React.FC<{ count?: number; className?: string }> = ({
  count = 4,
  className,
}) => (
  <div className={cn("space-y-2.5", className)} aria-busy="true" aria-label="Loading items">
    {Array.from({ length: count }).map((_, idx) => (
      <div
        key={idx}
        className="rounded-md border border-[#1C1C21] bg-[#141418] p-3 space-y-2"
      >
        <div className="flex items-center justify-between gap-3">
          <Skeleton className="h-3.5 w-44" />
          <Skeleton className="h-4 w-16" />
        </div>
        <Skeleton className="h-2.5 w-3/4" />
      </div>
    ))}
  </div>
);

export const PageSkeleton: React.FC<{ label?: string }> = ({ label = "Loading view" }) => (
  <div className="space-y-5" aria-busy="true" aria-label={label}>
    <div className="rounded-lg border border-[#1C1C21] bg-[#0E0E11] p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
      <div className="space-y-2 flex-1">
        <Skeleton className="h-4 w-36" />
        <Skeleton className="h-6 w-64" />
        <Skeleton className="h-3 w-full max-w-md" />
      </div>
      <div className="flex gap-2">
        <Skeleton className="h-8 w-24" />
        <Skeleton className="h-8 w-28" />
      </div>
    </div>
    <KpiGridSkeleton count={4} />
    <TableSkeleton rows={5} cols={5} />
  </div>
);
