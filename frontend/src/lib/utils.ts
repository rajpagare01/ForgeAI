import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

export function formatDate(dateString?: string | null): string {
  if (!dateString || !dateString.trim()) {
    return "Unknown date";
  }
  try {
    const parsed = Date.parse(dateString);
    if (!Number.isFinite(parsed)) {
      return "Unknown date";
    }
    const d = new Date(parsed);
    return d.toLocaleDateString("en-US", {
      month: "short",
      day: "numeric",
      hour: "2-digit",
      minute: "2-digit",
    });
  } catch {
    return "Unknown date";
  }
}

export function truncateSha(sha: string, len: number = 7): string {
  if (!sha) return "";
  return sha.substring(0, len);
}
