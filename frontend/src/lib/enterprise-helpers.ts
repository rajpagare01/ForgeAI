export interface GlobalSearchHit {
  type: string;
  id: string;
  title: string;
  subtitle: string;
  keyOrRef?: string | null;
  href: string;
  score: number;
  metadata?: Record<string, unknown>;
}

export interface DoraMetricsSummary {
  projectId: string;
  windowDays: number;
  totalProductionDeployments: number;
  deploymentFrequencyPerDay: number;
  deploymentFrequencyPerWeek: number;
  deploymentFrequencyBand: string;
  medianLeadTimeHours: number;
  averageLeadTimeHours: number;
  leadTimeSamples: number;
  leadTimeBand: string;
  failedProductionDeployments: number;
  changeFailureRatePct: number;
  changeFailureRateBand: string;
  resolvedIncidentsCount: number;
  openIncidentsCount: number;
  medianMttrMinutes: number;
  averageMttrMinutes: number;
  mttrBand: string;
  performanceBand: string;
}

export function getDoraBandColorClass(band?: string | null): string {
  switch ((band || "").toUpperCase()) {
    case "ELITE":
      return "border-emerald-500/40 bg-emerald-950/30 text-emerald-300";
    case "HIGH":
      return "border-sky-500/40 bg-sky-950/30 text-sky-300";
    case "MEDIUM":
      return "border-amber-500/40 bg-amber-950/30 text-amber-300";
    default:
      return "border-rose-500/40 bg-rose-950/30 text-rose-300";
  }
}

export function groupSearchHitsByType(hits: GlobalSearchHit[]): Record<string, GlobalSearchHit[]> {
  const grouped: Record<string, GlobalSearchHit[]> = {};
  for (const hit of hits || []) {
    const key = hit.type || "other";
    if (!grouped[key]) grouped[key] = [];
    grouped[key].push(hit);
  }
  return grouped;
}

export function buildAuditExplorerQueryString(filters: {
  service?: string;
  actorId?: string;
  eventType?: string;
  from?: string;
  to?: string;
  q?: string;
  page?: number;
  size?: number;
  format?: "json" | "csv";
}): string {
  const params = new URLSearchParams();
  if (filters.service) params.set("service", filters.service);
  if (filters.actorId) params.set("actorId", filters.actorId);
  if (filters.eventType) params.set("eventType", filters.eventType);
  if (filters.from) params.set("from", filters.from);
  if (filters.to) params.set("to", filters.to);
  if (filters.q) params.set("q", filters.q);
  if (typeof filters.page === "number") params.set("page", String(filters.page));
  if (typeof filters.size === "number") params.set("size", String(filters.size));
  if (filters.format) params.set("format", filters.format);
  return params.toString();
}

export function formatMttrDuration(minutes?: number | null): string {
  if (minutes == null || Number.isNaN(minutes)) return "0m";
  if (minutes < 60) return `${minutes.toFixed(1)}m`;
  const hours = minutes / 60;
  if (hours < 24) return `${hours.toFixed(1)}h`;
  return `${(hours / 24).toFixed(1)}d`;
}
