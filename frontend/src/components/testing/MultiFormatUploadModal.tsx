"use client";

import React, { useState } from "react";
import { CoverageFormat, TestReportFormat, TestRun } from "@/types";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Loader2, Upload } from "lucide-react";

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  repositories: Array<{ id: string; fullName: string; name: string; latestObservedSha?: string }>;
  existingRuns: TestRun[];
  onSuccess?: (message: string) => void;
}

export const MultiFormatUploadModal: React.FC<Props> = ({
  open,
  onOpenChange,
  repositories,
  existingRuns,
  onSuccess,
}) => {
  const [uploadKind, setUploadKind] = useState<"REPORT" | "COVERAGE">("REPORT");
  const [reportFormat, setReportFormat] = useState<TestReportFormat>("PLAYWRIGHT_JSON");
  const [coverageFormat, setCoverageFormat] = useState<CoverageFormat>("JACOCO_XML");
  const [targetRunId, setTargetRunId] = useState<string>("NEW");
  const [repoId, setRepoId] = useState<string>(repositories[0]?.id || "");
  const [branch, setBranch] = useState<string>("main");
  const [commitSha, setCommitSha] = useState<string>("1111111111111111111111111111111111111111");
  const [rawContent, setRawContent] = useState<string>("");
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    try {
      let effectiveRunId = targetRunId;
      if (effectiveRunId === "NEW") {
        const effectiveRepo = repoId || repositories[0]?.id;
        if (!effectiveRepo) {
          throw new Error("Please select a target repository.");
        }
        const sha = commitSha.trim().padEnd(40, "0").slice(0, 40);
        const createdRun = await apiClient.post<TestRun>("/api/v1/test-runs", {
          repositoryId: effectiveRepo,
          commitSha: sha,
          headBranch: branch || "main",
        });
        effectiveRunId = createdRun.id;
      }

      const payload: File | string = selectedFile ?? rawContent;
      if (!payload || (typeof payload === "string" && !payload.trim())) {
        throw new Error("Please attach a report file or paste payload content.");
      }

      if (uploadKind === "REPORT") {
        const res = await apiClient.uploadFormattedTestReport<{ ingestedCount?: number }>(
          effectiveRunId,
          reportFormat,
          payload
        );
        if (targetRunId === "NEW") {
          await apiClient.post(`/api/v1/test-runs/${effectiveRunId}/complete`, {});
        }
        onSuccess?.(`Ingested ${res.ingestedCount ?? 0} ${reportFormat} test result(s).`);
      } else {
        const cov = await apiClient.uploadCoverageReport<{ lineCoveragePct?: number }>(
          effectiveRunId,
          coverageFormat,
          payload,
          branch || "main"
        );
        onSuccess?.(`Ingested ${coverageFormat} coverage (${cov.lineCoveragePct ?? 0}% line).`);
      }
      setRawContent("");
      setSelectedFile(null);
      onOpenChange(false);
    } catch (err) {
      setError(formatUserError(err, "Unable to ingest the selected report or coverage artifact."));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogHeader>
        <div className="flex items-center justify-between w-full">
          <div>
            <DialogTitle>Ingest Multi-Format Test &amp; Coverage Reports</DialogTitle>
            <DialogDescription>
              Upload JUnit, TestNG, Playwright, Jest, Pytest, Allure, SARIF test reports or JaCoCo/Cobertura/LCOV coverage.
            </DialogDescription>
          </div>
          <DialogClose onClose={() => onOpenChange(false)} />
        </div>
      </DialogHeader>

      <form onSubmit={handleSubmit} className="space-y-3 my-3">
        {error && (
          <div className="rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            {error}
          </div>
        )}

        <div className="grid grid-cols-2 gap-2">
          <Button
            type="button"
            size="sm"
            variant={uploadKind === "REPORT" ? "default" : "outline"}
            onClick={() => setUploadKind("REPORT")}
            className="h-8 text-xs"
          >
            Test Report
          </Button>
          <Button
            type="button"
            size="sm"
            variant={uploadKind === "COVERAGE" ? "default" : "outline"}
            onClick={() => setUploadKind("COVERAGE")}
            className="h-8 text-xs"
          >
            Code Coverage
          </Button>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">Format</label>
            {uploadKind === "REPORT" ? (
              <select
                aria-label="Multi Format Test Report"
                value={reportFormat}
                onChange={(e) => setReportFormat(e.target.value as TestReportFormat)}
                className="w-full bg-[#09090B] border border-[#26262C] rounded-md p-2 text-xs text-zinc-200"
              >
                <option value="JUNIT_XML">JUnit XML</option>
                <option value="TESTNG_XML">TestNG XML</option>
                <option value="PLAYWRIGHT_JSON">Playwright JSON</option>
                <option value="JEST_JSON">Jest JSON</option>
                <option value="PYTEST_JSON">Pytest JSON</option>
                <option value="ALLURE_JSON">Allure JSON</option>
                <option value="SARIF_JSON">SARIF JSON</option>
              </select>
            ) : (
              <select
                aria-label="Coverage Format"
                value={coverageFormat}
                onChange={(e) => setCoverageFormat(e.target.value as CoverageFormat)}
                className="w-full bg-[#09090B] border border-[#26262C] rounded-md p-2 text-xs text-zinc-200"
              >
                <option value="JACOCO_XML">JaCoCo XML</option>
                <option value="COBERTURA_XML">Cobertura XML</option>
                <option value="LCOV">LCOV (lcov.info)</option>
              </select>
            )}
          </div>

          <div className="space-y-1">
            <label className="text-xs font-medium text-zinc-300">Target Run</label>
            <select
              aria-label="Target Test Run"
              value={targetRunId}
              onChange={(e) => setTargetRunId(e.target.value)}
              className="w-full bg-[#09090B] border border-[#26262C] rounded-md p-2 text-xs text-zinc-200"
            >
              <option value="NEW">+ Create New Run</option>
              {existingRuns.slice(0, 25).map((r) => (
                <option key={r.id} value={r.id}>
                  {r.repositoryFullName} · {r.commitSha.slice(0, 7)} ({r.status})
                </option>
              ))}
            </select>
          </div>
        </div>

        {targetRunId === "NEW" && (
          <div className="grid grid-cols-3 gap-2">
            <select
              aria-label="Repository for New Run"
              value={repoId || repositories[0]?.id || ""}
              onChange={(e) => setRepoId(e.target.value)}
              className="bg-[#09090B] border border-[#26262C] rounded-md p-2 text-xs text-zinc-200"
            >
              {repositories.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.fullName}
                </option>
              ))}
            </select>
            <Input value={branch} onChange={(e) => setBranch(e.target.value)} placeholder="Branch" />
            <Input value={commitSha} onChange={(e) => setCommitSha(e.target.value)} placeholder="Commit SHA" />
          </div>
        )}

        <div className="space-y-1">
          <label className="text-xs font-medium text-zinc-300">Upload File (Optional)</label>
          <Input
            type="file"
            accept=".xml,.json,.info,.lcov,.txt"
            onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
          />
        </div>

        <div className="space-y-1">
          <label className="text-xs font-medium text-zinc-300">Or Paste Raw Report Content</label>
          <textarea
            value={rawContent}
            onChange={(e) => setRawContent(e.target.value)}
            rows={6}
            placeholder="Paste XML, JSON, or LCOV text..."
            className="w-full font-mono text-[11px] bg-[#09090B] border border-[#26262C] rounded-md p-2 text-zinc-300"
          />
        </div>

        <DialogFooter>
          <Button type="button" variant="outline" size="sm" onClick={() => onOpenChange(false)} className="h-8 text-xs">
            Cancel
          </Button>
          <Button type="submit" size="sm" disabled={submitting} className="h-8 text-xs">
            {submitting ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : <Upload className="h-3 w-3 mr-1" />}
            Upload Report
          </Button>
        </DialogFooter>
      </form>
    </Dialog>
  );
};
