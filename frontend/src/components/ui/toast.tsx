"use client";

import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from "react";
import { AlertCircle, CheckCircle2, Info, AlertTriangle, X } from "lucide-react";

export type ToastVariant = "success" | "error" | "warning" | "info";

export interface ToastOptions {
  id?: string;
  title?: string;
  message: string;
  variant?: ToastVariant;
  durationMs?: number;
  actionLabel?: string;
  onAction?: () => void;
}

interface ToastEntry extends ToastOptions {
  id: string;
  variant: ToastVariant;
}

interface ToastContextValue {
  toast: (options: ToastOptions) => string;
  success: (message: string, title?: string) => string;
  error: (message: string, options?: Omit<ToastOptions, "message" | "variant">) => string;
  warning: (message: string, title?: string) => string;
  info: (message: string, title?: string) => string;
  dismiss: (id: string) => void;
}

const ToastContext = createContext<ToastContextValue | undefined>(undefined);

export const ToastProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [toasts, setToasts] = useState<ToastEntry[]>([]);
  const timersRef = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());
  const counterRef = useRef(0);

  const dismiss = useCallback((id: string) => {
    const timer = timersRef.current.get(id);
    if (timer) {
      clearTimeout(timer);
      timersRef.current.delete(id);
    }
    setToasts((prev) => prev.filter((item) => item.id !== id));
  }, []);

  useEffect(() => {
    const timers = timersRef.current;
    return () => {
      for (const timer of timers.values()) {
        clearTimeout(timer);
      }
      timers.clear();
    };
  }, []);

  const toast = useCallback(
    (options: ToastOptions): string => {
      const id = options.id || `toast-${Date.now()}-${++counterRef.current}`;
      const variant: ToastVariant = options.variant || "info";
      const durationMs = options.durationMs ?? (variant === "error" ? 6500 : 4200);

      setToasts((prev) => {
        const filtered = prev.filter((t) => t.id !== id);
        return [...filtered.slice(-4), { ...options, id, variant }];
      });

      const prevTimer = timersRef.current.get(id);
      if (prevTimer) clearTimeout(prevTimer);

      if (durationMs > 0) {
        const timer = setTimeout(() => {
          timersRef.current.delete(id);
          setToasts((prev) => prev.filter((t) => t.id !== id));
        }, durationMs);
        timersRef.current.set(id, timer);
      }

      return id;
    },
    []
  );

  const success = useCallback(
    (message: string, title?: string) => toast({ message, title, variant: "success" }),
    [toast]
  );

  const error = useCallback(
    (message: string, options?: Omit<ToastOptions, "message" | "variant">) =>
      toast({ ...options, message, variant: "error" }),
    [toast]
  );

  const warning = useCallback(
    (message: string, title?: string) => toast({ message, title, variant: "warning" }),
    [toast]
  );

  const info = useCallback(
    (message: string, title?: string) => toast({ message, title, variant: "info" }),
    [toast]
  );

  return (
    <ToastContext.Provider value={{ toast, success, error, warning, info, dismiss }}>
      {children}
      <div
        aria-live="polite"
        aria-label="Notifications"
        className="pointer-events-none fixed bottom-4 right-4 z-[80] flex w-[calc(100vw-2rem)] max-w-sm flex-col gap-2"
      >
        {toasts.map((item) => {
          const isError = item.variant === "error";
          const styleMap: Record<ToastVariant, string> = {
            success: "border-emerald-500/35 bg-[#0E1713]/95 text-emerald-100",
            error: "border-rose-500/40 bg-[#180E10]/95 text-rose-100",
            warning: "border-amber-500/35 bg-[#17130B]/95 text-amber-100",
            info: "border-[#2A2A32] bg-[#111115]/95 text-zinc-100",
          };
          const iconMap: Record<ToastVariant, React.ReactNode> = {
            success: <CheckCircle2 className="h-4 w-4 shrink-0 text-emerald-400 mt-0.5" />,
            error: <AlertCircle className="h-4 w-4 shrink-0 text-rose-400 mt-0.5" />,
            warning: <AlertTriangle className="h-4 w-4 shrink-0 text-amber-400 mt-0.5" />,
            info: <Info className="h-4 w-4 shrink-0 text-sky-400 mt-0.5" />,
          };
          return (
            <div
              key={item.id}
              role={isError ? "alert" : "status"}
              className={`pointer-events-auto flex items-start gap-2.5 rounded-lg border px-3.5 py-2.5 text-xs shadow-2xl backdrop-blur-md transition-all ${styleMap[item.variant]}`}
            >
              {iconMap[item.variant]}
              <div className="min-w-0 flex-1 space-y-0.5">
                {item.title && <div className="font-semibold text-[12px] leading-tight">{item.title}</div>}
                <div className="text-[11px] leading-relaxed opacity-95 break-words">{item.message}</div>
                {item.actionLabel && item.onAction && (
                  <button
                    type="button"
                    onClick={() => {
                      item.onAction?.();
                      dismiss(item.id);
                    }}
                    className="mt-1 inline-flex text-[11px] font-medium underline underline-offset-2 hover:opacity-80 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-300 rounded cursor-pointer"
                  >
                    {item.actionLabel}
                  </button>
                )}
              </div>
              <button
                type="button"
                onClick={() => dismiss(item.id)}
                aria-label="Dismiss notification"
                className="shrink-0 rounded p-0.5 opacity-65 hover:opacity-100 hover:bg-white/10 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-300 cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          );
        })}
      </div>
    </ToastContext.Provider>
  );
};

export function useToast(): ToastContextValue {
  const ctx = useContext(ToastContext);
  if (!ctx) {
    throw new Error("useToast must be used within a ToastProvider");
  }
  return ctx;
}
