import * as React from "react";
import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "@/lib/utils";

const badgeVariants = cva(
  "inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-[11px] font-mono font-medium leading-none border transition-colors",
  {
    variants: {
      variant: {
        default: "border-[#2a2a32] bg-[#141418] text-zinc-200",
        secondary: "border-[#22222a] bg-[#101014] text-zinc-300",
        success: "border-emerald-500/35 bg-emerald-950/35 text-emerald-300",
        warning: "border-amber-500/35 bg-amber-950/35 text-amber-200",
        destructive: "border-rose-500/35 bg-rose-950/35 text-rose-200",
        violet: "border-violet-500/35 bg-violet-950/35 text-violet-200",
        outline: "border-[#2c2c35] bg-transparent text-zinc-300",
        riskLow: "border-emerald-500/35 bg-emerald-950/35 text-emerald-300",
        riskMedium: "border-amber-500/35 bg-amber-950/35 text-amber-200",
        riskHigh: "border-rose-500/40 bg-rose-950/40 text-rose-200 font-semibold",
      },
    },
    defaultVariants: {
      variant: "default",
    },
  }
);

export interface BadgeProps
  extends React.HTMLAttributes<HTMLSpanElement>,
    VariantProps<typeof badgeVariants> {}

function Badge({ className, variant, ...props }: BadgeProps) {
  return <span className={cn(badgeVariants({ variant }), className)} {...props} />;
}

export { Badge, badgeVariants };
