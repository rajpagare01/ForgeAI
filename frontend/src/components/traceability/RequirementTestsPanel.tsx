"use client";

import React, { useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { RequirementTestTraceResponse } from "@/types";
import { AlertCircle, CheckCircle2, ChevronDown, ChevronRight, FlaskConical, Loader2, XCircle } from "lucide-react";
import { Badge } from "@/components/ui/badge";

interface RequirementTestsPanelProps {
  requirementKey: string;
  defaultExpanded?: boolean;
}

export function RequirementTestsPanel({
  requirementKey,
  defaultExpanded = false,
}: RequirementTestsPanelProps) {
  const [expanded, setExpanded] = useState(defaultExpanded);
  const [data, setData] = useState<RequirementTestTraceResponse | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setExpanded(defaultExpanded);
    setData(null);
    setError(null);
  }, [requirementKey, defaultExpanded]);

  useEffect(() => {
    if (!expanded || !requirementKey || data !== null) return;
    let active = true;
    setIsLoading(true);
    setError(null);
    apiClient
      .getRequirementTests<RequirementTestTraceResponse>(requirementKey)
      .then((res) => {
        if (active) setData(res);
      })
      .catch((err) => {
        if (active) setError(formatUserError(err, "Failed to load requirement test evidence."));
      })
      .finally(() => {
        if (active) setIsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [expanded, requirementKey, data]);

  if (!requirementKey) return null;

  return (
    <div className="rounded-md border border-[#1C1C21] bg-[#09090B]">
      <button
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          setExpanded((prev) => !prev);
        }}
        className="flex w-full items-center justify-between px-3 py-2 text-left text-xs hover:bg-[#141418] transition-colors rounded-md"
      >
        <div className="flex items-center gap-2">
          {expanded ? (
            <ChevronDown className="h-3.5 w-3.5 text-zinc-400" />
          ) : (
            <ChevronRight className="h-3.5 w-3.5 text-zinc-400" />
          )}
          <FlaskConical className="h-3.5 w-3.5 text-zinc-400" />
          <span className="font-medium text-zinc-200">
            Linked Test Evidence for <code className="font-mono text-zinc-100">{requirementKey}</code>
          </span>
        </div>

        {data && (
          <div className="flex items-center gap-1.5 font-mono text-[10px]">
            <Badge variant="outline" className="border-emerald-900/60 text-emerald-300">
              {data.passedTests} passed
            </Badge>
            {data.failedTests > 0 && (
              <Badge variant="destructive" className="text-[10px]">
                {data.failedTests} failed
              </Badge>
            )}
            <Badge variant="outline" className="border-[#26262C] text-zinc-400">
              {data.totalTests} total
            </Badge>
          </div>
        )}
      </button>

      {expanded && (
        <div className="px-3 pb-3 pt-1 border-t border-[#1C1C21] space-y-2">
          {isLoading ? (
            <div className="flex items-center gap-2 py-2 text-xs text-zinc-400">
              <Loader2 className="h-3.5 w-3.5 animate-spin" />
              Fetching requirement-linked test cases...
            </div>
          ) : error ? (
            <div className="flex items-center gap-2 text-xs text-rose-300 py-1">
              <AlertCircle className="h-3.5 w-3.5 text-rose-400 shrink-0" />
              <span>{error}</span>
            </div>
          ) : !data || data.tests.length === 0 ? (
            <div className="text-[11px] text-zinc-500 py-1">
              No test cases annotated with <code className="font-mono">{requirementKey}</code> in this workspace yet.
            </div>
          ) : (
            <div className="space-y-1.5 max-h-48 overflow-y-auto">
              {data.tests.map((tc) => {
                const status = (tc.latestStatus || "UNKNOWN").toUpperCase();
                return (
                  <div
                    key={tc.testCaseId}
                    className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#0E0E11] px-2.5 py-1.5 text-[11px]"
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      {status === "PASSED" ? (
                        <CheckCircle2 className="h-3.5 w-3.5 text-emerald-400 shrink-0" />
                      ) : status === "FAILED" ? (
                        <XCircle className="h-3.5 w-3.5 text-rose-400 shrink-0" />
                      ) : (
                        <FlaskConical className="h-3.5 w-3.5 text-zinc-400 shrink-0" />
                      )}
                      <div className="min-w-0">
                        <div className="font-mono text-zinc-200 truncate">{tc.testName}</div>
                        {tc.classname && (
                          <div className="font-mono text-[10px] text-zinc-500 truncate">{tc.classname}</div>
                        )}
                      </div>
                    </div>
                    <Badge
                      variant={status === "FAILED" ? "destructive" : "outline"}
                      className={`text-[9px] font-mono shrink-0 ${
                        status === "PASSED" ? "border-emerald-900/60 text-emerald-300" : "border-[#26262C] text-zinc-400"
                      }`}
                    >
                      {status}
                    </Badge>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
