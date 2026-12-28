"use client";

import React from "react";
import { AlertTriangle, Loader2 } from "lucide-react";
import { Button } from "./button";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "./dialog";

export interface ConfirmDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: string;
  description: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  variant?: "destructive" | "default";
  isPending?: boolean;
  error?: string | null;
  onConfirm: () => void | Promise<void>;
}

export const ConfirmDialog: React.FC<ConfirmDialogProps> = ({
  open,
  onOpenChange,
  title,
  description,
  confirmLabel = "Confirm",
  cancelLabel = "Cancel",
  variant = "destructive",
  isPending = false,
  error = null,
  onConfirm,
}) => {
  return (
    <Dialog open={open} onOpenChange={(next) => !isPending && onOpenChange(next)} maxWidthClass="max-w-md">
      <DialogHeader>
        <div className="flex items-start gap-2.5 pr-4">
          {variant === "destructive" && (
            <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-rose-500/30 bg-rose-950/30 text-rose-400">
              <AlertTriangle className="h-4 w-4" />
            </div>
          )}
          <div>
            <DialogTitle>{title}</DialogTitle>
            <DialogDescription className="mt-1 leading-relaxed">{description}</DialogDescription>
          </div>
        </div>
        <DialogClose onClose={() => !isPending && onOpenChange(false)} />
      </DialogHeader>

      {error && (
        <div
          role="alert"
          className="mt-3 rounded-md border border-rose-500/30 bg-rose-950/25 px-3 py-2 text-xs text-rose-200"
        >
          {error}
        </div>
      )}

      <DialogFooter>
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={isPending}
          onClick={() => onOpenChange(false)}
        >
          {cancelLabel}
        </Button>
        <Button
          type="button"
          variant={variant === "destructive" ? "destructive" : "default"}
          size="sm"
          disabled={isPending}
          onClick={() => void onConfirm()}
          className="gap-1.5"
        >
          {isPending && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
          {confirmLabel}
        </Button>
      </DialogFooter>
    </Dialog>
  );
};
