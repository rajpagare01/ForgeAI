"use client";

import React, { useEffect, useState, useRef } from "react";
import { useRouter } from "next/navigation";
import {
  Search,
  FolderGit2,
  CheckSquare,
  FileText,
  GitPullRequest,
  FlaskConical,
  Code2,
  AlertTriangle,
  X,
  ArrowRight,
} from "lucide-react";
import { apiClient } from "@/lib/api-client";
import { GlobalSearchHit } from "@/lib/enterprise-helpers";

interface GlobalSearchApiResponse {
  query: string;
  totalCount: number;
  results: GlobalSearchHit[];
  countsByType: Record<string, number>;
  degradedServices: string[];
}

const TYPE_OPTIONS = [
  { key: "", label: "All" },
  { key: "projects", label: "Projects" },
  { key: "tasks", label: "Tasks" },
  { key: "requirements", label: "Requirements" },
  { key: "repositories", label: "Repos" },
  { key: "test_runs", label: "Test Runs" },
  { key: "code", label: "Code" },
];

function hitIcon(type: string) {
  switch (type) {
    case "project":
      return <FolderGit2 className="h-3.5 w-3.5 text-sky-400" />;
    case "task":
      return <CheckSquare className="h-3.5 w-3.5 text-emerald-400" />;
    case "requirement":
      return <FileText className="h-3.5 w-3.5 text-amber-400" />;
    case "repository":
      return <GitPullRequest className="h-3.5 w-3.5 text-purple-400" />;
    case "test_run":
      return <FlaskConical className="h-3.5 w-3.5 text-cyan-400" />;
    default:
      return <Code2 className="h-3.5 w-3.5 text-zinc-400" />;
  }
}

export const CommandPalette: React.FC = () => {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [typeFilter, setTypeFilter] = useState("");
  const [loading, setLoading] = useState(false);
  const [data, setData] = useState<GlobalSearchApiResponse | null>(null);
  const [selectedIndex, setSelectedIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setOpen((prev) => !prev);
      } else if (e.key === "Escape" && open) {
        setOpen(false);
      }
    };
    const onOpenEvent = () => setOpen(true);
    window.addEventListener("keydown", onKeyDown);
    window.addEventListener("forgeai:open-command-palette", onOpenEvent);
    return () => {
      window.removeEventListener("keydown", onKeyDown);
      window.removeEventListener("forgeai:open-command-palette", onOpenEvent);
    };
  }, [open]);

  useEffect(() => {
    if (open) {
      setTimeout(() => inputRef.current?.focus(), 20);
    }
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const trimmed = query.trim();
    if (!trimmed) {
      setData(null);
      return;
    }

    let cancelled = false;
    const timer = setTimeout(async () => {
      setLoading(true);
      try {
        const params = new URLSearchParams({ q: trimmed, limit: "20" });
        if (typeFilter) params.set("types", typeFilter);
        const res = await apiClient.get<GlobalSearchApiResponse>(`/api/v1/search?${params.toString()}`);
        if (!cancelled) {
          setData(res);
          setSelectedIndex(0);
        }
      } catch {
        if (!cancelled) {
          setData({ query: trimmed, totalCount: 0, results: [], countsByType: {}, degradedServices: [] });
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    }, 220);

    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
  }, [open, query, typeFilter]);

  if (!open) return null;

  const hits = data?.results || [];

  const handleNavigate = (hit: GlobalSearchHit) => {
    setOpen(false);
    router.push(hit.href || "/");
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center bg-black/70 backdrop-blur-xs pt-20 px-4"
      onClick={() => setOpen(false)}
      role="dialog"
      aria-label="Global Command Palette Search"
    >
      <div
        className="w-full max-w-2xl rounded-lg border border-[#26262C] bg-[#0E0E11] shadow-2xl overflow-hidden"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center gap-2.5 border-b border-[#1C1C21] px-3.5 py-2.5">
          <Search className="h-4 w-4 text-zinc-400 shrink-0" />
          <input
            ref={inputRef}
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "ArrowDown" && hits.length > 0) {
                e.preventDefault();
                setSelectedIndex((prev) => (prev + 1) % hits.length);
              } else if (e.key === "ArrowUp" && hits.length > 0) {
                e.preventDefault();
                setSelectedIndex((prev) => (prev - 1 + hits.length) % hits.length);
              } else if (e.key === "Enter" && hits[selectedIndex]) {
                e.preventDefault();
                handleNavigate(hits[selectedIndex]);
              }
            }}
            placeholder="Search across projects, tasks, requirements, repositories, test runs, and semantic code..."
            className="flex-1 bg-transparent text-xs text-zinc-100 placeholder-zinc-500 focus:outline-none"
          />
          <button
            type="button"
            onClick={() => setOpen(false)}
            className="rounded p-1 text-zinc-500 hover:bg-[#141418] hover:text-zinc-200 cursor-pointer"
            aria-label="Close search palette"
          >
            <X className="h-3.5 w-3.5" />
          </button>
        </div>

        <div className="flex items-center gap-1.5 border-b border-[#1C1C21] bg-[#0B0B0E] px-3 py-1.5 overflow-x-auto">
          {TYPE_OPTIONS.map((opt) => (
            <button
              key={opt.label}
              type="button"
              onClick={() => setTypeFilter(opt.key)}
              className={`rounded px-2 py-0.5 text-[11px] font-medium transition-colors cursor-pointer ${
                typeFilter === opt.key
                  ? "bg-zinc-100 text-zinc-950"
                  : "bg-[#141418] text-zinc-400 hover:text-zinc-200"
              }`}
            >
              {opt.label}
            </button>
          ))}
        </div>

        {data?.degradedServices && data.degradedServices.length > 0 && (
          <div className="flex items-center gap-2 bg-amber-950/30 border-b border-amber-500/30 px-3.5 py-1.5 text-[11px] text-amber-300">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span>Partial results — degraded downstream services: {data.degradedServices.join(", ")}</span>
          </div>
        )}

        <div className="max-h-96 overflow-y-auto divide-y divide-[#1C1C21]">
          {!query.trim() ? (
            <div className="p-8 text-center text-xs text-zinc-500">
              Type a keyword, task key, commit SHA, or symbol name to fan out search across ForgeAI services.
            </div>
          ) : loading ? (
            <div className="p-8 text-center text-xs text-zinc-400 font-mono">Searching services...</div>
          ) : hits.length === 0 ? (
            <div className="p-8 text-center text-xs text-zinc-500">
              No matching records found for &ldquo;{query.trim()}&rdquo;.
            </div>
          ) : (
            hits.map((hit, idx) => (
              <button
                key={`${hit.type}-${hit.id}-${idx}`}
                type="button"
                onClick={() => handleNavigate(hit)}
                className={`flex w-full items-center justify-between gap-3 px-3.5 py-2.5 text-left transition-colors cursor-pointer ${
                  idx === selectedIndex ? "bg-[#17171D]" : "hover:bg-[#141418]"
                }`}
              >
                <div className="flex items-center gap-2.5 min-w-0">
                  <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded border border-[#26262C] bg-[#09090B]">
                    {hitIcon(hit.type)}
                  </div>
                  <div className="min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="truncate text-xs font-medium text-zinc-100">{hit.title}</span>
                      {hit.keyOrRef && (
                        <span className="rounded border border-[#26262C] bg-[#09090B] px-1.5 py-0.2 font-mono text-[10px] text-zinc-400">
                          {hit.keyOrRef}
                        </span>
                      )}
                    </div>
                    <p className="truncate text-[11px] text-zinc-400">{hit.subtitle}</p>
                  </div>
                </div>
                <ArrowRight className="h-3.5 w-3.5 shrink-0 text-zinc-500" />
              </button>
            ))
          )}
        </div>
      </div>
    </div>
  );
};
