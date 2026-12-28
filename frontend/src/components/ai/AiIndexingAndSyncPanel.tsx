"use client";

import React, { useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  AiIndexEnqueueResponse,
  AiIndexJobStatus,
  AiPushSyncResponse,
} from "@/types";
import {
  AlertCircle,
  CheckCircle2,
  Cpu,
  GitCommit,
  Loader2,
  Play,
  RefreshCw,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";

interface AiIndexingAndSyncPanelProps {
  repositoryId: string;
  repositoryName?: string;
  defaultCommitSha?: string;
  defaultBranch?: string;
}

const TERMINAL_JOB_STATES = new Set(["COMPLETED", "FAILED", "CANCELLED", "DEAD_LETTER"]);

export function AiIndexingAndSyncPanel({
  repositoryId,
  repositoryName,
  defaultCommitSha = "HEAD",
  defaultBranch = "main",
}: AiIndexingAndSyncPanelProps) {
  const [commitSha, setCommitSha] = useState(defaultCommitSha);
  const [filePath, setFilePath] = useState("src/index.ts");
  const [fileContent, setFileContent] = useState("");
  const [generateDocs, setGenerateDocs] = useState(true);

  const [activeJobId, setActiveJobId] = useState<string>("");
  const [jobStatus, setJobStatus] = useState<AiIndexJobStatus | null>(null);
  const [pushSyncResult, setPushSyncResult] = useState<AiPushSyncResponse | null>(null);
  const [isEnqueuing, setIsEnqueuing] = useState(false);
  const [isPushing, setIsPushing] = useState(false);
  const [isPolling, setIsPolling] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const filePathId = React.useId();
  const commitShaId = React.useId();
  const fileContentId = React.useId();

  useEffect(() => {
    setCommitSha(defaultCommitSha || "HEAD");
    setActiveJobId("");
    setJobStatus(null);
    setPushSyncResult(null);
    setError(null);
  }, [defaultCommitSha, repositoryId]);

  useEffect(() => {
    if (!activeJobId) return;
    let active = true;
    let timer: ReturnType<typeof setTimeout> | null = null;

    const poll = async () => {
      if (!active) return;
      setIsPolling(true);
      try {
        const res = await apiClient.getAiJobStatus<AiIndexJobStatus>(activeJobId);
        if (!active) return;
        setJobStatus(res);
        if (!TERMINAL_JOB_STATES.has((res.status || "").toUpperCase())) {
          timer = setTimeout(poll, 2500);
        }
      } catch (err) {
        if (active) setError(formatUserError(err, "Failed to poll indexing job status."));
      } finally {
        if (active) setIsPolling(false);
      }
    };

    void poll();
    return () => {
      active = false;
      if (timer) clearTimeout(timer);
    };
  }, [activeJobId]);

  const handleEnqueueIndex = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!repositoryId || !filePath.trim()) return;
    setIsEnqueuing(true);
    setError(null);
    setPushSyncResult(null);
    try {
      const resp = await apiClient.enqueueAiIndex<AiIndexEnqueueResponse>({
        repository_id: repositoryId,
        commit_sha: commitSha.trim() || "HEAD",
        files: [
          {
            file_path: filePath.trim(),
            content: fileContent,
            status: "modified",
          },
        ],
      });
      if (resp.job_id) {
        setActiveJobId(resp.job_id);
      }
    } catch (err) {
      setError(formatUserError(err, "Failed to enqueue durable AST/vector index job."));
    } finally {
      setIsEnqueuing(false);
    }
  };

  const handlePushSync = async () => {
    if (!repositoryId || !filePath.trim()) return;
    setIsPushing(true);
    setError(null);
    try {
      const resp = await apiClient.triggerAiPushSync<AiPushSyncResponse>({
        repository_id: repositoryId,
        commit_sha: commitSha.trim() || "HEAD",
        ref: `refs/heads/${defaultBranch || "main"}`,
        files: [
          {
            file_path: filePath.trim(),
            status: "modified",
            content: fileContent,
          },
        ],
        commit_message: "Manual incremental AI sync",
        generate_docs: generateDocs,
      });
      setPushSyncResult(resp);
      if (resp.job_id) {
        setActiveJobId(String(resp.job_id));
      }
    } catch (err) {
      setError(formatUserError(err, "Failed to trigger incremental push sync."));
    } finally {
      setIsPushing(false);
    }
  };

  const jobStateUpper = (jobStatus?.status || "").toUpperCase();

  return (
    <Card className="border-[#1C1C21] bg-[#0E0E11]">
      <CardHeader className="pb-3">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
          <div>
            <CardTitle className="text-xs font-semibold uppercase tracking-wider text-zinc-200 flex items-center gap-2">
              <Cpu className="h-4 w-4 text-zinc-400" />
              AST Indexing Queue &amp; Incremental Push Sync
            </CardTitle>
            <CardDescription className="text-xs text-zinc-400 mt-0.5">
              Enqueue files into pgvector/AST workers or run incremental push sync for{" "}
              <span className="font-mono text-zinc-200">{repositoryName || repositoryId.slice(0, 8)}</span>.
            </CardDescription>
          </div>
          {activeJobId && (
            <Badge variant="outline" className="font-mono text-[10px] border-[#26262C] text-zinc-300">
              Job: {activeJobId.slice(0, 8)} ({jobStateUpper || "POLLING"})
            </Badge>
          )}
        </div>
      </CardHeader>

      <CardContent className="space-y-3 pt-0">
        {error && (
          <div className="flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        <form onSubmit={handleEnqueueIndex} className="space-y-2.5">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
            <div className="sm:col-span-2 space-y-1">
              <label htmlFor={filePathId} className="sr-only">Target file path</label>
              <Input
                id={filePathId}
                value={filePath}
                onChange={(e) => setFilePath(e.target.value)}
                placeholder="File path (e.g. src/auth/jwt.ts)"
                className="h-8 text-xs font-mono"
                required
              />
            </div>
            <div className="space-y-1">
              <label htmlFor={commitShaId} className="sr-only">Commit SHA</label>
              <Input
                id={commitShaId}
                value={commitSha}
                onChange={(e) => setCommitSha(e.target.value)}
                placeholder="Commit SHA"
                className="h-8 text-xs font-mono"
              />
            </div>
          </div>

          <div>
            <label htmlFor={fileContentId} className="sr-only">Optional source snippet</label>
            <textarea
              id={fileContentId}
              value={fileContent}
              onChange={(e) => setFileContent(e.target.value)}
              rows={3}
              placeholder="Optional source snippet to index / scan..."
              className="w-full rounded-md border border-[#2a2a33] bg-[#09090B] p-2 text-xs font-mono text-zinc-100 placeholder-zinc-500 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400/60"
            />
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2">
            <label className="flex items-center gap-1.5 text-xs text-zinc-300 cursor-pointer">
              <input
                type="checkbox"
                checked={generateDocs}
                onChange={(e) => setGenerateDocs(e.target.checked)}
              />
              Refresh auto-docs on push sync
            </label>

            <div className="flex items-center gap-2 flex-wrap">
              <Button
                type="submit"
                size="sm"
                variant="outline"
                disabled={isEnqueuing || !repositoryId}
                className="h-7 text-xs gap-1.5 border-[#26262C]"
              >
                {isEnqueuing ? <Loader2 className="h-3 w-3 animate-spin" /> : <Play className="h-3 w-3" />}
                Enqueue AST Index
              </Button>
              <Button
                type="button"
                size="sm"
                onClick={() => void handlePushSync()}
                disabled={isPushing || !repositoryId}
                className="h-7 text-xs gap-1.5 bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
              >
                {isPushing ? <Loader2 className="h-3 w-3 animate-spin" /> : <GitCommit className="h-3 w-3" />}
                Run Incremental Push Sync
              </Button>
            </div>
          </div>
        </form>

        {jobStatus && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 text-xs space-y-1.5">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                {jobStateUpper === "COMPLETED" ? (
                  <CheckCircle2 className="h-3.5 w-3.5 text-emerald-400" />
                ) : (
                  <RefreshCw className={`h-3.5 w-3.5 text-sky-400 ${isPolling ? "animate-spin" : ""}`} />
                )}
                <span className="font-semibold text-zinc-200">
                  Index Job Status: <code className="font-mono">{jobStatus.status}</code>
                </span>
              </div>
              <span className="font-mono text-[11px] text-zinc-400">
                Attempts: {jobStatus.attempt_count}/{jobStatus.max_attempts} · Files: {jobStatus.files_count}
              </span>
            </div>
            {jobStatus.last_error && (
              <div className="text-[11px] font-mono text-rose-300">{jobStatus.last_error}</div>
            )}
          </div>
        )}

        {pushSyncResult && (
          <div className="rounded border border-emerald-900/50 bg-emerald-950/15 p-3 text-xs text-emerald-200 space-y-1">
            <div className="font-semibold">
              Push Sync Complete: <code className="font-mono">{pushSyncResult.status}</code>
            </div>
            <div className="font-mono text-[11px] text-emerald-300/90 flex flex-wrap gap-3">
              <span>Commit: {(pushSyncResult.commit_sha || "").slice(0, 7)}</span>
              {typeof pushSyncResult.files_processed === "number" && (
                <span>Files processed: {pushSyncResult.files_processed}</span>
              )}
              {typeof pushSyncResult.chunks_indexed === "number" && (
                <span>Chunks indexed: {pushSyncResult.chunks_indexed}</span>
              )}
              {typeof pushSyncResult.edges_indexed === "number" && (
                <span>Edges indexed: {pushSyncResult.edges_indexed}</span>
              )}
              {typeof pushSyncResult.secrets_detected === "number" && (
                <span>Secrets detected: {pushSyncResult.secrets_detected}</span>
              )}
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
