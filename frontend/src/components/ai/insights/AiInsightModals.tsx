"use client";

import React from "react";
import {
  AlertTriangle,
  ArrowRight,
  Boxes,
  CheckCircle2,
  History,
  Info,
  KeyRound,
  Loader2,
  RefreshCw,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";

export interface SecurityFindingModalItem {
  title: string;
  file_path: string;
  line_number?: number | null;
  redacted_evidence: string;
  remediation: string;
}

export interface SecretScanModalData {
  secrets_found: number;
  critical_count: number;
  files_scanned: number;
  scan_time_ms: number;
  findings: SecurityFindingModalItem[];
  summary: string;
}

export interface RescanModalData {
  before_risk_score: number;
  after_risk_score: number;
  risk_delta: number;
  before_critical_count: number;
  after_critical_count: number;
  merge_readiness_delta: string;
  findings_resolved: string[];
  is_clean: boolean;
  summary: string;
}

export interface DependencySecurityModalData {
  status: string;
  code_level_security: string;
  secret_scanning: string;
  dependency_cve_database: string;
  summary: string;
}

export interface AnalysisHistoryModalItem {
  analysis_id: string;
  created_at: string;
  risk_score: number;
  risk_level: string;
  merge_readiness: string;
  resolved_findings_from_previous: string[];
  new_findings_from_previous: string[];
}

export interface AiApiErrorModalState {
  isOpen: boolean;
  message?: string | null;
  hasLastAnalysis?: boolean;
  timestamp?: string | null;
  repoName?: string | null;
  prNumber?: number | string | null;
  errorMessage?: string | null;
}

interface RescanModalProps {
  open: boolean;
  onClose: () => void;
  isLoading: boolean;
  result: RescanModalData | null;
}

export const RescanModal: React.FC<RescanModalProps> = ({ open, onClose, isLoading, result }) => (
  <Dialog
    open={open}
    onOpenChange={(next) => {
      if (!next) onClose();
    }}
    maxWidthClass="max-w-2xl"
    ariaLabel="Authoritative Differential Re-Scan"
  >
    <DialogHeader>
      <div className="flex items-start justify-between gap-3 w-full">
        <div className="flex items-center gap-2.5">
          <RefreshCw className="h-4 w-4 text-emerald-400 shrink-0" />
          <DialogTitle>Authoritative Differential Re-Scan</DialogTitle>
        </div>
        <DialogClose onClose={onClose} />
      </div>
    </DialogHeader>

    <div className="my-4">
      {isLoading ? (
        <div className="py-10 text-center space-y-3">
          <Loader2 className="h-7 w-7 animate-spin text-zinc-400 mx-auto" />
          <p className="text-xs text-zinc-300 font-mono">
            Executing authoritative re-scan pipeline and verifying finding removal...
          </p>
        </div>
      ) : result ? (
        <div className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 font-mono tabular-nums text-xs">
            <div className="p-3 rounded-md border border-[#1C1C21] bg-[#09090B] space-y-1">
              <span className="text-[10px] uppercase font-semibold text-zinc-400">Deterministic Risk</span>
              <div className="flex items-center gap-2">
                <span className="text-zinc-400 line-through">{Number(result.before_risk_score ?? 0).toFixed(1)}</span>
                <ArrowRight className="h-3 w-3 text-zinc-500" />
                <span
                  className={`text-base font-semibold ${
                    Number(result.after_risk_score ?? 0) <= Number(result.before_risk_score ?? 0)
                      ? "text-emerald-400"
                      : "text-rose-400"
                  }`}
                >
                  {Number(result.after_risk_score ?? 0).toFixed(1)}
                </span>
              </div>
              <span className={`text-[10px] ${Number(result.risk_delta ?? 0) >= 0 ? "text-emerald-400" : "text-rose-400"}`}>
                {Number(result.risk_delta ?? 0) >= 0
                  ? `−${Number(result.risk_delta ?? 0).toFixed(1)} pts reduced`
                  : `+${Math.abs(Number(result.risk_delta ?? 0)).toFixed(1)} pts increased`}
              </span>
            </div>

            <div className="p-3 rounded-md border border-[#1C1C21] bg-[#09090B] space-y-1">
              <span className="text-[10px] uppercase font-semibold text-zinc-400">Critical Findings</span>
              <div className="flex items-center gap-2">
                <span className="text-zinc-400 line-through">{result.before_critical_count ?? 0}</span>
                <ArrowRight className="h-3 w-3 text-zinc-500" />
                <span className="text-base font-semibold text-emerald-400">{result.after_critical_count ?? 0}</span>
              </div>
              <span className="text-[10px] text-zinc-400">
                Resolved: <strong className="text-emerald-400">{Array.isArray(result.findings_resolved) ? result.findings_resolved.length : 0}</strong>
              </span>
            </div>

            <div className="p-3 rounded-md border border-[#1C1C21] bg-[#09090B] space-y-1">
              <span className="text-[10px] uppercase font-semibold text-zinc-400">Merge Readiness</span>
              <div className="text-xs font-semibold text-zinc-100 truncate">
                {result.merge_readiness_delta}
              </div>
              <span className="text-[10px] text-zinc-500">
                Status: {result.is_clean ? "CLEAN" : "UPDATED"}
              </span>
            </div>
          </div>

          {Array.isArray(result.findings_resolved) && result.findings_resolved.length > 0 && (
            <div className="p-3 rounded-md border border-emerald-900/60 bg-emerald-950/20 space-y-2">
              <div className="text-xs font-semibold text-emerald-300 flex items-center gap-1.5 font-mono tabular-nums">
                <CheckCircle2 className="h-4 w-4 text-emerald-400" />
                Confirmed Resolved Findings ({result.findings_resolved.length})
              </div>
              <div className="flex flex-wrap gap-1.5">
                {result.findings_resolved.map((rule, idx) => (
                  <Badge key={idx} variant="outline" className="text-[10px] font-mono text-emerald-300 border-emerald-900/60 bg-emerald-950/30">
                    &check; {rule}
                  </Badge>
                ))}
              </div>
            </div>
          )}

          <p className="text-xs font-mono text-zinc-300 bg-[#09090B] p-3 rounded-md border border-[#1C1C21] leading-relaxed">
            {result.summary}
          </p>
          <div className="text-[11px] text-zinc-400">
            Note: ForgeAI marks findings as fixed solely through deterministic re-analysis, never through unverified LLM claims.
          </div>
        </div>
      ) : null}
    </div>

    <DialogFooter>
      <Button type="button" variant="outline" size="sm" onClick={onClose} className="text-xs px-4">
        Close
      </Button>
    </DialogFooter>
  </Dialog>
);

interface SecretScanModalProps {
  open: boolean;
  onClose: () => void;
  isLoading: boolean;
  result: SecretScanModalData | null;
}

export const SecretScanModal: React.FC<SecretScanModalProps> = ({ open, onClose, isLoading, result }) => (
  <Dialog
    open={open}
    onOpenChange={(next) => {
      if (!next) onClose();
    }}
    maxWidthClass="max-w-2xl"
    ariaLabel="On-Demand Secret Exposure Scan"
  >
    <DialogHeader>
      <div className="flex items-start justify-between gap-3 w-full">
        <div className="flex items-center gap-2.5">
          <KeyRound className="h-4 w-4 text-zinc-400 shrink-0" />
          <div>
            <DialogTitle>On-Demand Secret Exposure Scan</DialogTitle>
            <DialogDescription className="font-mono text-[11px]">
              High-Entropy Heuristics &bull; Zero Raw Secret Leakage Guaranteed
            </DialogDescription>
          </div>
        </div>
        <DialogClose onClose={onClose} />
      </div>
    </DialogHeader>

    <div className="my-4">
      {isLoading ? (
        <div className="py-10 text-center space-y-3">
          <Loader2 className="h-7 w-7 animate-spin text-zinc-400 mx-auto" />
          <p className="text-xs text-zinc-300 font-mono">
            Scanning repository snapshot and active PR changes for exposed credentials...
          </p>
        </div>
      ) : result ? (
        <div className="space-y-4">
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 font-mono tabular-nums text-xs">
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Secrets Found</span>
              <span className={`text-base font-semibold ${result.secrets_found > 0 ? "text-rose-400" : "text-emerald-400"}`}>
                {result.secrets_found}
              </span>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Critical</span>
              <span className="text-base font-semibold text-rose-400">{result.critical_count}</span>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Files Scanned</span>
              <span className="text-base font-semibold text-zinc-100">{result.files_scanned}</span>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Scan Duration</span>
              <span className="text-base font-semibold text-zinc-100">
                {(result.scan_time_ms ?? 0).toFixed(0)}ms
              </span>
            </div>
          </div>

          {Array.isArray(result.findings) && result.findings.length > 0 ? (
            <div className="space-y-2 max-h-60 overflow-y-auto">
              {result.findings.map((sf, idx) => (
                <div key={idx} className="p-3 rounded-lg border border-rose-900/60 bg-rose-950/15 text-xs space-y-1.5 font-mono">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-rose-300 font-semibold">{sf.title}</span>
                    <Badge variant="destructive" className="text-[9px] uppercase">
                      ACTIVE EXPOSURE
                    </Badge>
                  </div>
                  <div className="text-zinc-400 text-[11px] tabular-nums">
                    Location: <span className="text-zinc-200">{sf.file_path}:{sf.line_number || 1}</span>
                  </div>
                  <div className="p-2 rounded-md bg-[#09090B] border border-[#1C1C21] text-amber-300 text-[11px]">
                    Evidence: <span className="font-semibold">{sf.redacted_evidence}</span>
                  </div>
                  <div className="text-[11px] text-zinc-300">
                    Action: <span className="text-emerald-400">{sf.remediation}</span>
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <div className="p-6 rounded-lg border border-[#1C1C21] bg-[#09090B] text-center text-xs text-emerald-400 font-mono flex items-center justify-center gap-2">
              <CheckCircle2 className="h-4 w-4 shrink-0" />
              Zero exposed credentials or secret keys detected across analyzed files.
            </div>
          )}

          <p className="text-xs text-zinc-400 font-mono bg-[#09090B] p-2.5 rounded-md border border-[#1C1C21]">
            {result.summary ||
              `Scan complete: ${result.findings?.length ?? 0} potential secret exposure(s) detected across scanned files.`}
          </p>
        </div>
      ) : null}
    </div>

    <DialogFooter>
      <Button type="button" variant="outline" size="sm" onClick={onClose} className="text-xs px-4">
        Close
      </Button>
    </DialogFooter>
  </Dialog>
);

interface DependencySecurityModalProps {
  open: boolean;
  onClose: () => void;
  isLoading: boolean;
  data: DependencySecurityModalData | null;
}

export const DependencySecurityModal: React.FC<DependencySecurityModalProps> = ({ open, onClose, isLoading, data }) => (
  <Dialog
    open={open}
    onOpenChange={(next) => {
      if (!next) onClose();
    }}
    maxWidthClass="max-w-2xl"
    ariaLabel="Dependency Security and CVE Intelligence"
  >
    <DialogHeader>
      <div className="flex items-start justify-between gap-3 w-full">
        <div className="flex items-center gap-2.5">
          <Boxes className="h-4 w-4 text-sky-400 shrink-0" />
          <div>
            <DialogTitle>Dependency Security &amp; CVE Intelligence</DialogTitle>
            <DialogDescription className="font-mono text-[11px]">
              Truthful Evidence Reporting &bull; Maven, npm, Python Ecosystems
            </DialogDescription>
          </div>
        </div>
        <DialogClose onClose={onClose} />
      </div>
    </DialogHeader>

    <div className="my-4">
      {isLoading ? (
        <div className="py-10 text-center space-y-3">
          <Loader2 className="h-7 w-7 animate-spin text-zinc-400 mx-auto" />
          <p className="text-xs text-zinc-300 font-mono">Checking dependency manifest security status...</p>
        </div>
      ) : data ? (
        <div className="space-y-4">
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 font-mono text-xs">
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Status</span>
              <Badge variant="outline" className="text-[10px] font-mono text-sky-300 border-sky-900/60 bg-sky-950/20">
                {data.status}
              </Badge>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Code-Level Security</span>
              <span className="font-semibold text-emerald-400">{data.code_level_security}</span>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">Secret Scanning</span>
              <span className="font-semibold text-emerald-400">{data.secret_scanning}</span>
            </div>
            <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B]">
              <span className="text-[10px] uppercase text-zinc-400 block">CVE Database</span>
              <span className={`font-semibold ${data.dependency_cve_database === "CONFIGURED" ? "text-emerald-400" : "text-amber-400"}`}>
                {data.dependency_cve_database}
              </span>
            </div>
          </div>

          <div className="p-3.5 rounded-lg border border-sky-900/60 bg-sky-950/20 text-xs text-sky-200 space-y-1 leading-relaxed">
            <div className="font-semibold text-sky-100 flex items-center gap-1.5 font-mono">
              <Info className="h-4 w-4 text-sky-400 shrink-0" />
              Truthful Partial Evidence Contract
            </div>
            <p>
              External commercial CVE feeds are unconfigured. Manifest parsing for <strong>Maven (pom.xml)</strong>, <strong>npm (package.json)</strong>, and <strong>Python (requirements.txt)</strong> is active. ForgeAI never manufactures synthetic CVEs.
            </p>
          </div>

          <p className="text-xs font-mono text-zinc-300 bg-[#09090B] p-2.5 rounded-md border border-[#1C1C21]">
            {data.summary}
          </p>
        </div>
      ) : null}
    </div>

    <DialogFooter>
      <Button type="button" variant="outline" size="sm" onClick={onClose} className="text-xs px-4">
        Close
      </Button>
    </DialogFooter>
  </Dialog>
);

interface AnalysisHistoryModalProps {
  open: boolean;
  onClose: () => void;
  isLoading: boolean;
  items: AnalysisHistoryModalItem[];
}

export const AnalysisHistoryModal: React.FC<AnalysisHistoryModalProps> = ({ open, onClose, isLoading, items }) => (
  <Dialog
    open={open}
    onOpenChange={(next) => {
      if (!next) onClose();
    }}
    maxWidthClass="max-w-2xl"
    ariaLabel="Authoritative Analysis History and Progression"
  >
    <DialogHeader>
      <div className="flex items-start justify-between gap-3 w-full">
        <div className="flex items-center gap-2.5">
          <History className="h-4 w-4 text-zinc-400 shrink-0" />
          <div>
            <DialogTitle>Authoritative Analysis History &amp; Progression</DialogTitle>
            <DialogDescription className="font-mono text-[11px]">
              Chronological Differential Audit Trail
            </DialogDescription>
          </div>
        </div>
        <DialogClose onClose={onClose} />
      </div>
    </DialogHeader>

    <div className="my-4">
      {isLoading ? (
        <div className="py-10 text-center space-y-3">
          <Loader2 className="h-7 w-7 animate-spin text-zinc-400 mx-auto" />
          <p className="text-xs text-zinc-300 font-mono">Loading analysis history for entity...</p>
        </div>
      ) : Array.isArray(items) && items.length > 0 ? (
        <div className="space-y-3 max-h-80 overflow-y-auto font-mono text-xs">
          {items.map((item, idx) => (
            <div key={item.analysis_id || idx} className="p-3.5 rounded-md border border-[#1C1C21] bg-[#09090B] space-y-2">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-2 tabular-nums">
                  <span className="font-semibold text-zinc-100">
                    Analysis #{(item.analysis_id || "").substring(0, 8)}
                  </span>
                  <Badge variant="outline" className="text-[9px] border-[#26262C] text-zinc-300">
                    Risk: {Number.isFinite(Number(item.risk_score)) ? Number(item.risk_score).toFixed(1) : "0.0"} ({item.risk_level || "UNKNOWN"})
                  </Badge>
                </div>
                <span className="text-[10px] text-zinc-400 tabular-nums">
                  {item.created_at && Number.isFinite(Date.parse(item.created_at))
                    ? new Date(item.created_at).toLocaleTimeString()
                    : "—"}
                </span>
              </div>

              <div className="flex items-center gap-2 text-[11px]">
                <span className="text-zinc-400">Merge Decision:</span>
                <strong className={String(item.merge_readiness || "").includes("BLOCKED") ? "text-rose-300" : "text-emerald-300"}>
                  {String(item.merge_readiness || "UNKNOWN")}
                </strong>
              </div>

              {Array.isArray(item.resolved_findings_from_previous) && item.resolved_findings_from_previous.length > 0 && (
                <div className="text-[11px] text-emerald-400 flex items-center gap-1.5 flex-wrap">
                  <span>Resolved:</span>
                  {item.resolved_findings_from_previous.map((r, rIdx) => (
                    <span key={rIdx} className="px-1.5 py-0.5 rounded bg-emerald-950/30 border border-emerald-900/60">
                      &check; {r}
                    </span>
                  ))}
                </div>
              )}

              {Array.isArray(item.new_findings_from_previous) && item.new_findings_from_previous.length > 0 && (
                <div className="text-[11px] text-amber-400 flex items-center gap-1.5 flex-wrap">
                  <span>New:</span>
                  {item.new_findings_from_previous.map((n, nIdx) => (
                    <span key={nIdx} className="px-1.5 py-0.5 rounded bg-amber-950/30 border border-amber-900/60">
                      + {n}
                    </span>
                  ))}
                </div>
              )}
            </div>
          ))}
        </div>
      ) : (
        <div className="p-6 rounded-md border border-[#1C1C21] bg-[#09090B] text-center text-xs text-zinc-400 font-mono">
          No previous analysis iterations recorded yet for this entity.
        </div>
      )}
    </div>

    <DialogFooter>
      <Button type="button" variant="outline" size="sm" onClick={onClose} className="text-xs px-4">
        Close
      </Button>
    </DialogFooter>
  </Dialog>
);

interface AiApiUnavailableModalProps {
  state: AiApiErrorModalState;
  onClose: () => void;
  onRetry: () => void;
  retryDisabled: boolean;
  isRetrying: boolean;
}

export const AiApiUnavailableModal: React.FC<AiApiUnavailableModalProps> = ({
  state,
  onClose,
  onRetry,
  retryDisabled,
  isRetrying,
}) => (
  <Dialog
    open={state.isOpen}
    onOpenChange={(next) => {
      if (!next) onClose();
    }}
    maxWidthClass="max-w-lg"
    ariaLabel="AI Service Notification"
  >
    <DialogHeader>
      <div className="flex items-start justify-between gap-3 w-full">
        <div className="flex items-center gap-3">
          <div className="p-2 rounded-md bg-amber-950/40 border border-amber-900/60 text-amber-400">
            <AlertTriangle className="h-5 w-5" />
          </div>
          <div>
            <DialogTitle>AI Service Notification</DialogTitle>
            <DialogDescription className="font-mono text-[11px]">
              AI Service Status: Unreachable / Offline
            </DialogDescription>
          </div>
        </div>
        <DialogClose onClose={onClose} />
      </div>
    </DialogHeader>

    <div className="my-4 space-y-3">
      <div className="p-3.5 rounded-lg border border-amber-900/60 bg-amber-950/20 text-amber-200">
        <p className="text-sm font-semibold text-amber-200">{state.message}</p>
        {state.hasLastAnalysis && (
          <p className="text-xs text-amber-300/90 mt-2 font-mono tabular-nums">
            Showing last analysis recorded on: <span className="font-semibold underline">{state.timestamp}</span>
            {state.repoName && <span> for <strong>{state.repoName}</strong></span>}
            {state.prNumber && <span> (PR #{state.prNumber})</span>}.
          </p>
        )}
      </div>

      {state.errorMessage && (
        <div className="p-2.5 rounded-md border border-[#1C1C21] bg-[#09090B] text-[11px] font-mono text-zinc-400 break-words">
          <span className="text-zinc-500">Error trace:</span> {state.errorMessage}
        </div>
      )}

      <p className="text-xs text-zinc-400 leading-relaxed">
        {state.hasLastAnalysis
          ? "ForgeAI automatically preserved your last successful analysis from cache so you can continue reviewing security assessments, AST graphs, and test recommendations without disruption."
          : "The AI engine is currently unreachable. Please verify that your AI Service Docker container is running and healthy."}
      </p>
    </div>

    <DialogFooter>
      <Button type="button" variant="outline" size="sm" onClick={onClose} className="text-xs px-4">
        {state.hasLastAnalysis ? "Inspect Last Analysis" : "Close"}
      </Button>
      <Button
        type="button"
        variant="default"
        size="sm"
        onClick={onRetry}
        disabled={retryDisabled}
        className="text-xs px-4 flex items-center gap-1.5"
      >
        {isRetrying ? <Loader2 className="h-3.5 w-3.5 animate-spin mr-1" /> : <RefreshCw className="h-3.5 w-3.5 mr-1" />}
        Retry AI API
      </Button>
    </DialogFooter>
  </Dialog>
);
