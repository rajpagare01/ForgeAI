"use client";

import React, { useEffect, useState, useCallback } from "react";
import { Download, Search, ShieldCheck, AlertTriangle } from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { buildAuditExplorerQueryString } from "@/lib/enterprise-helpers";
import { Card, CardDescription, CardTitle } from "@/components/ui/card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

interface UnifiedAuditItem {
  id: string;
  service: string;
  actorUserId?: string | null;
  eventType: string;
  entityType: string;
  entityId: string;
  action: string;
  outcome: string;
  correlationId?: string | null;
  traceId?: string | null;
  createdAt?: string | null;
}

interface AuditExplorerPageResponse {
  items: UnifiedAuditItem[];
  totalItems: number;
  page: number;
  size: number;
  totalPages: number;
  degradedServices: string[];
}

export const AuditExplorerPanel: React.FC = () => {
  const [service, setService] = useState("");
  const [actorId, setActorId] = useState("");
  const [eventType, setEventType] = useState("");
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<AuditExplorerPageResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchAudit = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const qs = buildAuditExplorerQueryString({
        service: service || undefined,
        actorId: actorId.trim() || undefined,
        eventType: eventType.trim() || undefined,
        q: query.trim() || undefined,
        page,
        size: 25,
        format: "json",
      });
      const res = await apiClient.get<AuditExplorerPageResponse>(`/api/v1/operations/audit-explorer?${qs}`);
      setData(res);
    } catch (err) {
      setError(formatUserError(err, "Unable to query unified cross-service audit explorer"));
    } finally {
      setLoading(false);
    }
  }, [service, actorId, eventType, query, page]);

  useEffect(() => {
    void fetchAudit();
  }, [fetchAudit]);

  const handleExport = async (format: "csv" | "json") => {
    setExporting(true);
    setError(null);
    try {
      const qs = buildAuditExplorerQueryString({
        service: service || undefined,
        actorId: actorId.trim() || undefined,
        eventType: eventType.trim() || undefined,
        q: query.trim() || undefined,
        format,
      });
      const url = `${apiClient.getBaseUrl()}/api/v1/operations/audit-explorer?${qs}`;
      const token = apiClient.getAccessToken();
      const res = await fetch(url, {
        headers: token ? { Authorization: `Bearer ${token}` } : {},
      });
      if (!res.ok) throw new Error(`Export failed with status ${res.status}`);
      const blob = await res.blob();
      const href = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = href;
      a.download = `forgeai-audit-explorer.${format}`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(href);
    } catch (err) {
      setError(formatUserError(err, "Audit export failed"));
    } finally {
      setExporting(false);
    }
  };

  return (
    <Card className="p-4 border-[#1C1C21] bg-[#0E0E11] space-y-3">
      <div className="flex items-center justify-between flex-wrap gap-2 pb-2 border-b border-[#1C1C21]">
        <div>
          <CardTitle className="text-xs font-semibold text-zinc-100 flex items-center gap-2">
            <ShieldCheck className="h-3.5 w-3.5 text-sky-400" />
            Cross-Service Compliance Audit Explorer
          </CardTitle>
          <CardDescription className="text-[11px] text-zinc-500 mt-0.5">
            Federated immutable audit stream across identity, project, source-control, and testing services.
          </CardDescription>
        </div>
        <div className="flex items-center gap-2">
          <Button
            type="button"
            size="sm"
            variant="outline"
            disabled={exporting}
            onClick={() => void handleExport("csv")}
            className="h-7 text-[11px] gap-1 border-[#26262C]"
          >
            <Download className="h-3 w-3" /> Export CSV
          </Button>
          <Button
            type="button"
            size="sm"
            variant="outline"
            disabled={exporting}
            onClick={() => void handleExport("json")}
            className="h-7 text-[11px] gap-1 border-[#26262C]"
          >
            <Download className="h-3 w-3" /> Export JSON
          </Button>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-2">
        <select
          aria-label="Filter audit service"
          value={service}
          onChange={(e) => {
            setService(e.target.value);
            setPage(0);
          }}
          className="h-8 rounded-md border border-[#26262C] bg-[#09090B] px-2.5 text-xs text-zinc-100"
        >
          <option value="">All Services</option>
          <option value="project-service">project-service</option>
          <option value="identity-service">identity-service</option>
          <option value="source-control-service">source-control-service</option>
          <option value="testing-service">testing-service</option>
        </select>
        <Input
          placeholder="Event type (e.g. DEPLOYMENT)"
          value={eventType}
          onChange={(e) => {
            setEventType(e.target.value);
            setPage(0);
          }}
          className="h-8 text-xs"
        />
        <Input
          placeholder="Actor User ID"
          value={actorId}
          onChange={(e) => {
            setActorId(e.target.value);
            setPage(0);
          }}
          className="h-8 text-xs"
        />
        <Input
          placeholder="Search entity, action, trace..."
          value={query}
          onChange={(e) => {
            setQuery(e.target.value);
            setPage(0);
          }}
          icon={<Search className="h-3.5 w-3.5" />}
          className="h-8 text-xs lg:col-span-2"
        />
      </div>

      {data?.degradedServices && data.degradedServices.length > 0 && (
        <div className="flex items-center gap-2 rounded border border-amber-500/30 bg-amber-950/20 px-3 py-1.5 text-[11px] text-amber-300">
          <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
          <span>Degraded downstream audit feeds: {data.degradedServices.join(", ")}</span>
        </div>
      )}

      {error && (
        <div className="rounded border border-rose-500/30 bg-rose-950/20 px-3 py-1.5 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs text-zinc-300">
          <thead className="bg-[#0B0B0E] text-[10px] uppercase text-zinc-500 border-b border-[#1C1C21] font-mono">
            <tr>
              <th className="py-2 px-3">Timestamp</th>
              <th className="py-2 px-3">Service</th>
              <th className="py-2 px-3">Event Type</th>
              <th className="py-2 px-3">Entity</th>
              <th className="py-2 px-3">Action / Outcome</th>
              <th className="py-2 px-3">Actor / Trace</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-[#1C1C21]">
            {loading && (!data || data.items.length === 0) ? (
              <tr>
                <td colSpan={6} className="py-6 text-center text-zinc-500 font-mono">
                  Loading federated audit logs...
                </td>
              </tr>
            ) : !data || data.items.length === 0 ? (
              <tr>
                <td colSpan={6} className="py-6 text-center text-zinc-500">
                  No audit events match the active filters.
                </td>
              </tr>
            ) : (
              data.items.map((item, idx) => (
                <tr key={`${item.service}-${item.id || idx}`} className="hover:bg-[#141418]">
                  <td className="py-2 px-3 font-mono text-[11px] text-zinc-400">
                    {item.createdAt ? new Date(item.createdAt).toLocaleString() : "—"}
                  </td>
                  <td className="py-2 px-3">
                    <Badge variant="outline" className="font-mono text-[10px]">{item.service}</Badge>
                  </td>
                  <td className="py-2 px-3 font-mono text-[11px] text-zinc-200">{item.eventType}</td>
                  <td className="py-2 px-3 font-mono text-[11px] text-zinc-400">
                    {item.entityType}:{item.entityId?.slice(0, 12)}
                  </td>
                  <td className="py-2 px-3 font-mono text-[11px]">
                    <span className="text-zinc-200">{item.action}</span>{" "}
                    <span className={item.outcome === "SUCCESS" ? "text-emerald-400" : "text-rose-400"}>
                      [{item.outcome}]
                    </span>
                  </td>
                  <td className="py-2 px-3 font-mono text-[10px] text-zinc-500">
                    {item.actorUserId || "system"} · {item.traceId?.slice(0, 10) || "—"}
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      {data && data.totalPages > 1 && (
        <div className="flex items-center justify-between pt-2 text-[11px] text-zinc-400 font-mono">
          <span>
            Page {data.page + 1} of {data.totalPages} ({data.totalItems} total events)
          </span>
          <div className="flex gap-1.5">
            <Button
              type="button"
              size="sm"
              variant="outline"
              disabled={page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              className="h-7 px-2 text-[11px]"
            >
              Prev
            </Button>
            <Button
              type="button"
              size="sm"
              variant="outline"
              disabled={page + 1 >= data.totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="h-7 px-2 text-[11px]"
            >
              Next
            </Button>
          </div>
        </div>
      )}
    </Card>
  );
};
