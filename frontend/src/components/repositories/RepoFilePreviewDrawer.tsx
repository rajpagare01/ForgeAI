"use client";

import React, { useEffect, useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Repository } from "@/types";
import { AlertCircle, FileCode, Loader2, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

interface RepoFilePreviewDrawerProps {
  open: boolean;
  repository: Repository | null;
  workspaceId: string;
  onClose: () => void;
}

const PRESET_PATHS = ["README.md", "pom.xml", "package.json", "requirements.txt", ".github/CODEOWNERS"];

export function RepoFilePreviewDrawer({
  open,
  repository,
  workspaceId,
  onClose,
}: RepoFilePreviewDrawerProps) {
  const [filePath, setFilePath] = useState("README.md");
  const [gitRef, setGitRef] = useState("");
  const [content, setContent] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const fetchSeqRef = React.useRef(0);

  useEffect(() => {
    fetchSeqRef.current += 1;
    if (open && repository) {
      setGitRef(repository.defaultBranch || "main");
      setContent(null);
      setError(null);
      setIsLoading(false);
    }
  }, [open, repository]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
    };
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = prevOverflow;
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open, onClose]);

  const fetchContent = async (targetPath: string) => {
    if (!repository || !targetPath.trim()) return;
    const seq = ++fetchSeqRef.current;
    setIsLoading(true);
    setError(null);
    try {
      const text = await apiClient.getRepositoryFileContent(repository.id, targetPath.trim(), {
        workspaceId: workspaceId || undefined,
        ref: gitRef.trim() || repository.defaultBranch || undefined,
      });
      if (seq === fetchSeqRef.current) setContent(text);
    } catch (err) {
      if (seq === fetchSeqRef.current) {
        setContent(null);
        setError(formatUserError(err, `Could not load "${targetPath}".`));
      }
    } finally {
      if (seq === fetchSeqRef.current) setIsLoading(false);
    }
  };

  if (!open || !repository) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end"
      role="dialog"
      aria-modal="true"
      aria-label={`Source File Preview ${repository.fullName}`}
    >
      <div
        aria-hidden="true"
        className="fixed inset-0 bg-black/75 backdrop-blur-xs"
        onClick={onClose}
      />
      <div className="relative z-10 w-full max-w-2xl bg-[#0E0E11] border-l border-[#26262C] h-full flex flex-col shadow-2xl">
        <div className="flex items-center justify-between px-5 py-4 border-b border-[#1C1C21]">
          <div className="flex items-center gap-2 min-w-0">
            <FileCode className="h-4 w-4 text-zinc-300 shrink-0" />
            <div className="min-w-0">
              <h2 className="text-sm font-semibold text-zinc-100 truncate">
                Source File Preview — {repository.fullName}
              </h2>
              <p className="text-[11px] text-zinc-400">
                Fetch raw repository files on demand via source-control-service.
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="text-zinc-400 hover:text-zinc-100 p-1 rounded"
            aria-label="Close file preview"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="p-4 border-b border-[#1C1C21] space-y-2.5 bg-[#09090B]">
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void fetchContent(filePath);
            }}
            className="grid grid-cols-1 sm:grid-cols-6 gap-2"
          >
            <Input
              aria-label="Repository file path"
              value={filePath}
              onChange={(e) => setFilePath(e.target.value)}
              placeholder="path/to/file.ts"
              className="sm:col-span-3 h-8 text-xs font-mono"
              required
            />
            <Input
              aria-label="Git branch or commit SHA"
              value={gitRef}
              onChange={(e) => setGitRef(e.target.value)}
              placeholder="branch or SHA"
              className="sm:col-span-2 h-8 text-xs font-mono"
            />
            <Button
              type="submit"
              size="sm"
              disabled={isLoading || !filePath.trim()}
              className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
            >
              {isLoading ? "Loading..." : "Fetch File"}
            </Button>
          </form>

          <div className="flex flex-wrap items-center gap-1.5">
            <span className="text-[10px] font-mono text-zinc-500">Quick paths:</span>
            {PRESET_PATHS.map((preset) => (
              <button
                key={preset}
                type="button"
                onClick={() => {
                  setFilePath(preset);
                  void fetchContent(preset);
                }}
                className="px-2 py-0.5 rounded border border-[#26262C] bg-[#141418] text-[10px] font-mono text-zinc-300 hover:text-white hover:border-zinc-500"
              >
                {preset}
              </button>
            ))}
          </div>
        </div>

        <div className="flex-1 overflow-auto p-4">
          {isLoading ? (
            <div className="flex items-center justify-center py-12 text-xs text-zinc-400">
              <Loader2 className="h-4 w-4 animate-spin mr-2" />
              Fetching {filePath}...
            </div>
          ) : error ? (
            <div className="flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
              <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
              <span>{error}</span>
            </div>
          ) : content !== null ? (
            <pre className="text-[11px] font-mono text-zinc-200 bg-[#09090B] border border-[#1C1C21] rounded-md p-3 overflow-x-auto leading-relaxed whitespace-pre">
              {content || "(Empty file)"}
            </pre>
          ) : (
            <div className="text-xs text-zinc-500 text-center py-12 border border-dashed border-[#26262C] rounded-md">
              Select a quick path or enter a repository file path to inspect its contents.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
