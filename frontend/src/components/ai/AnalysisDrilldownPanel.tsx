"use client";

import React, { useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import {
  AiEngineeringActionRecord,
  AiMergeReadinessDetail,
  AiPatchProposalDetail,
  AiReliabilityAnalysisDetail,
  AiRemediationEffectivenessDetail,
  AiSecurityAnalysisDetail,
  AiTestImpactDetail,
} from "@/types";
import {
  AlertCircle,
  FileDiff,
  Gauge,
  Loader2,
  Scale,
  ShieldAlert,
  TestTube,
  Wrench,
} from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";

interface AnalysisDrilldownPanelProps {
  analysisId?: string | null;
  selectedActionId?: string | null;
}

type DrilldownTab = "security" | "reliability" | "actions" | "testImpact" | "mergeReadiness" | "patch" | "effectiveness";

export function AnalysisDrilldownPanel({
  analysisId,
  selectedActionId,
}: AnalysisDrilldownPanelProps) {
  const [activeTab, setActiveTab] = useState<DrilldownTab | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [securityData, setSecurityData] = useState<AiSecurityAnalysisDetail | null>(null);
  const [reliabilityData, setReliabilityData] = useState<AiReliabilityAnalysisDetail | null>(null);
  const [actionsData, setActionsData] = useState<AiEngineeringActionRecord[] | null>(null);
  const [testImpactData, setTestImpactData] = useState<AiTestImpactDetail | null>(null);
  const [mergeReadinessData, setMergeReadinessData] = useState<AiMergeReadinessDetail | null>(null);
  const [patchData, setPatchData] = useState<AiPatchProposalDetail | null>(null);
  const [effectivenessData, setEffectivenessData] = useState<AiRemediationEffectivenessDetail | null>(null);

  const reqSeqRef = React.useRef(0);

  React.useEffect(() => {
    reqSeqRef.current += 1;
    setActiveTab(null);
    setError(null);
    setIsLoading(false);
    setSecurityData(null);
    setReliabilityData(null);
    setActionsData(null);
    setTestImpactData(null);
    setMergeReadinessData(null);
  }, [analysisId]);

  React.useEffect(() => {
    setPatchData(null);
    setEffectivenessData(null);
  }, [selectedActionId]);

  const loadDrilldown = async (tab: DrilldownTab) => {
    const seq = ++reqSeqRef.current;
    setActiveTab(tab);
    setError(null);
    setIsLoading(true);
    try {
      if (tab === "security" && analysisId) {
        const res = await apiClient.getAiAnalysisSecurity<AiSecurityAnalysisDetail>(analysisId);
        if (seq === reqSeqRef.current) setSecurityData(res);
      } else if (tab === "reliability" && analysisId) {
        const res = await apiClient.getAiAnalysisReliability<AiReliabilityAnalysisDetail>(analysisId);
        if (seq === reqSeqRef.current) setReliabilityData(res);
      } else if (tab === "actions" && analysisId) {
        const res = await apiClient.getAiAnalysisActions<AiEngineeringActionRecord[]>(analysisId);
        if (seq === reqSeqRef.current) setActionsData(Array.isArray(res) ? res : []);
      } else if (tab === "testImpact" && analysisId) {
        const res = await apiClient.getAiTestImpact<AiTestImpactDetail>(analysisId);
        if (seq === reqSeqRef.current) setTestImpactData(res);
      } else if (tab === "mergeReadiness" && analysisId) {
        const res = await apiClient.getAiMergeReadiness<AiMergeReadinessDetail>(analysisId);
        if (seq === reqSeqRef.current) setMergeReadinessData(res);
      } else if (tab === "patch" && selectedActionId) {
        const res = await apiClient.getAiActionPatch<AiPatchProposalDetail>(selectedActionId);
        if (seq === reqSeqRef.current) setPatchData(res);
      } else if (tab === "effectiveness" && selectedActionId) {
        const res = await apiClient.getAiActionEffectiveness<AiRemediationEffectivenessDetail>(selectedActionId);
        if (seq === reqSeqRef.current) setEffectivenessData(res);
      }
    } catch (err) {
      if (seq === reqSeqRef.current) {
        setError(formatUserError(err, `Failed to load ${tab} details from AI service.`));
      }
    } finally {
      if (seq === reqSeqRef.current) setIsLoading(false);
    }
  };

  if (!analysisId && !selectedActionId) return null;

  return (
    <Card className="border-[#1C1C21] bg-[#0E0E11]">
      <CardHeader className="pb-3">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
          <div>
            <CardTitle className="text-xs font-semibold uppercase tracking-wider text-zinc-200 flex items-center gap-2">
              <Gauge className="h-4 w-4 text-zinc-400" />
              Authoritative Analysis &amp; Action API Drilldowns
            </CardTitle>
            <CardDescription className="text-xs text-zinc-400 mt-0.5">
              Query dedicated persisted telemetry endpoints for the active analysis and selected remediation action.
            </CardDescription>
          </div>
          {analysisId && (
            <Badge variant="outline" className="font-mono text-[10px] border-[#26262C] text-zinc-400">
              Analysis {analysisId.slice(0, 8)}
            </Badge>
          )}
        </div>
      </CardHeader>

      <CardContent className="space-y-3 pt-0">
        <div className="flex flex-wrap gap-1.5">
          {analysisId && (
            <>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "security" ? "default" : "outline"}
                onClick={() => void loadDrilldown("security")}
                className="h-7 text-[11px] gap-1"
              >
                <ShieldAlert className="h-3 w-3" />
                Security Audit
              </Button>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "reliability" ? "default" : "outline"}
                onClick={() => void loadDrilldown("reliability")}
                className="h-7 text-[11px] gap-1"
              >
                <AlertCircle className="h-3 w-3" />
                Reliability Audit
              </Button>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "actions" ? "default" : "outline"}
                onClick={() => void loadDrilldown("actions")}
                className="h-7 text-[11px] gap-1"
              >
                <Wrench className="h-3 w-3" />
                Derived Actions
              </Button>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "testImpact" ? "default" : "outline"}
                onClick={() => void loadDrilldown("testImpact")}
                className="h-7 text-[11px] gap-1"
              >
                <TestTube className="h-3 w-3" />
                Test Impact Strategy
              </Button>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "mergeReadiness" ? "default" : "outline"}
                onClick={() => void loadDrilldown("mergeReadiness")}
                className="h-7 text-[11px] gap-1"
              >
                <Gauge className="h-3 w-3" />
                Merge Readiness Verdict
              </Button>
            </>
          )}

          {selectedActionId && (
            <>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "patch" ? "default" : "outline"}
                onClick={() => void loadDrilldown("patch")}
                className="h-7 text-[11px] gap-1"
              >
                <FileDiff className="h-3 w-3" />
                Action Patch Diff
              </Button>
              <Button
                type="button"
                size="sm"
                variant={activeTab === "effectiveness" ? "default" : "outline"}
                onClick={() => void loadDrilldown("effectiveness")}
                className="h-7 text-[11px] gap-1"
              >
                <Scale className="h-3 w-3" />
                Action Effectiveness
              </Button>
            </>
          )}
        </div>

        {isLoading && (
          <div className="flex items-center gap-2 text-xs text-zinc-400 py-4">
            <Loader2 className="h-4 w-4 animate-spin" />
            Fetching authoritative endpoint data...
          </div>
        )}

        {error && (
          <div className="flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
            <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
            <span>{error}</span>
          </div>
        )}

        {!isLoading && !error && activeTab === "security" && securityData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between flex-wrap gap-2">
              <span className="font-semibold text-zinc-200">
                Security Status: <code className="font-mono">{securityData.security_status || "EVALUATED"}</code>
              </span>
              <span className="font-mono text-[11px] text-zinc-400">
                Crit: {securityData.critical_count ?? 0} · High: {securityData.high_count ?? 0} · Med:{" "}
                {securityData.medium_count ?? 0} · Findings: {securityData.findings?.length ?? 0}
              </span>
            </div>
            {securityData.findings && securityData.findings.length > 0 ? (
              <div className="space-y-1.5 max-h-56 overflow-y-auto">
                {securityData.findings.map((f, idx) => (
                  <div key={f.id || idx} className="p-2 rounded border border-[#1C1C21] bg-[#0E0E11] space-y-0.5">
                    <div className="flex items-center justify-between">
                      <span className="font-semibold text-zinc-200">{f.title || f.rule_id}</span>
                      <Badge variant="outline" className="text-[9px] font-mono border-[#26262C]">
                        {f.severity}
                      </Badge>
                    </div>
                    <div className="font-mono text-[10px] text-zinc-500">
                      {f.file_path}
                      {f.line_number ? `:${f.line_number}` : ""}
                    </div>
                    {f.description && <div className="text-[11px] text-zinc-400">{f.description}</div>}
                  </div>
                ))}
              </div>
            ) : (
              <div className="text-zinc-500 text-[11px]">{securityData.summary || "Zero security findings recorded."}</div>
            )}
          </div>
        )}

        {!isLoading && !error && activeTab === "reliability" && reliabilityData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between flex-wrap gap-2">
              <span className="font-semibold text-zinc-200">
                Reliability Status: <code className="font-mono">{reliabilityData.reliability_status || "EVALUATED"}</code>
              </span>
              <span className="font-mono text-[11px] text-zinc-400">
                Findings: {reliabilityData.findings?.length ?? 0} · Score: {reliabilityData.reliability_risk_score ?? 0}
              </span>
            </div>
            {reliabilityData.findings && reliabilityData.findings.length > 0 ? (
              <div className="space-y-1.5 max-h-56 overflow-y-auto">
                {reliabilityData.findings.map((f, idx) => (
                  <div key={f.id || idx} className="p-2 rounded border border-[#1C1C21] bg-[#0E0E11] space-y-0.5">
                    <div className="flex items-center justify-between">
                      <span className="font-semibold text-zinc-200">{f.title || f.rule_id}</span>
                      <Badge variant="outline" className="text-[9px] font-mono border-[#26262C]">
                        {f.severity}
                      </Badge>
                    </div>
                    <div className="font-mono text-[10px] text-zinc-500">
                      {f.file_path}
                      {f.line_number ? `:${f.line_number}` : ""}
                    </div>
                    {f.description && <div className="text-[11px] text-zinc-400">{f.description}</div>}
                  </div>
                ))}
              </div>
            ) : (
              <div className="text-zinc-500 text-[11px]">{reliabilityData.summary || "Zero reliability findings recorded."}</div>
            )}
          </div>
        )}

        {!isLoading && !error && activeTab === "actions" && actionsData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-1.5 text-xs max-h-56 overflow-y-auto">
            {actionsData.length === 0 ? (
              <div className="text-zinc-500 text-[11px]">No engineering actions persisted for this analysis.</div>
            ) : (
              actionsData.map((act) => (
                <div key={act.action_id} className="p-2 rounded border border-[#1C1C21] bg-[#0E0E11] flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <div className="font-semibold text-zinc-200 truncate">{act.title}</div>
                    <div className="font-mono text-[10px] text-zinc-500">
                      {act.action_id} · {act.action_type} · {act.severity}
                    </div>
                  </div>
                  <Badge variant="outline" className="text-[9px] font-mono border-[#26262C] shrink-0">
                    {act.status}
                  </Badge>
                </div>
              ))
            )}
          </div>
        )}

        {!isLoading && !error && activeTab === "testImpact" && testImpactData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between">
              <span className="font-semibold text-zinc-200">
                Test Impact Strategy ({testImpactData.confidence || "MEDIUM"})
              </span>
              <span className="font-mono text-[11px] text-zinc-400">
                Must Run: {testImpactData.must_run?.length ?? 0} · Should Run:{" "}
                {testImpactData.should_run?.length ?? 0} · Optional: {testImpactData.optional?.length ?? 0}
              </span>
            </div>
            {testImpactData.confidence_rationale && (
              <p className="text-[11px] text-zinc-400">{testImpactData.confidence_rationale}</p>
            )}
          </div>
        )}

        {!isLoading && !error && activeTab === "mergeReadiness" && mergeReadinessData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between">
              <span className="font-semibold text-zinc-200">
                Decision:{" "}
                <code className="font-mono text-zinc-100">
                  {mergeReadinessData.merge_readiness?.decision || "UNKNOWN"}
                </code>
              </span>
              <span className="font-mono text-[11px] text-zinc-400">
                Readiness Score: {mergeReadinessData.merge_readiness?.readiness_score ?? 0}/100 · Risk:{" "}
                {mergeReadinessData.risk_level} ({mergeReadinessData.risk_score ?? 0})
              </span>
            </div>
            {(mergeReadinessData.merge_readiness?.blocking_reasons || []).length > 0 && (
              <ul className="list-disc list-inside text-[11px] text-rose-300 space-y-0.5">
                {mergeReadinessData.merge_readiness!.blocking_reasons!.map((reason, idx) => (
                  <li key={idx}>{reason}</li>
                ))}
              </ul>
            )}
          </div>
        )}

        {!isLoading && !error && activeTab === "patch" && patchData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between">
              <span className="font-mono text-zinc-200">
                {patchData.target_file} {patchData.target_symbol ? `(${patchData.target_symbol})` : ""}
              </span>
              <Badge variant="outline" className="text-[9px] font-mono border-[#26262C]">
                {patchData.status || "PROPOSED"}
              </Badge>
            </div>
            {patchData.rationale && <p className="text-[11px] text-zinc-400">{patchData.rationale}</p>}
            <pre className="rounded bg-[#0E0E11] border border-[#1C1C21] p-2.5 overflow-x-auto font-mono text-[11px] max-h-60">
              {(patchData.unified_diff || "").split("\n").map((line, i) => (
                <div
                  key={i}
                  className={
                    line.startsWith("+") && !line.startsWith("+++")
                      ? "text-emerald-400"
                      : line.startsWith("-") && !line.startsWith("---")
                        ? "text-rose-400"
                        : line.startsWith("@@")
                          ? "text-sky-400"
                          : "text-zinc-300"
                  }
                >
                  {line || " "}
                </div>
              ))}
            </pre>
          </div>
        )}

        {!isLoading && !error && activeTab === "effectiveness" && effectivenessData && (
          <div className="rounded border border-[#1C1C21] bg-[#09090B] p-3 space-y-2 text-xs">
            <div className="flex items-center justify-between">
              <span className="font-semibold text-zinc-200">
                Risk Delta: {effectivenessData.before_risk_score} &rarr; {effectivenessData.after_risk_score} (-{effectivenessData.risk_delta})
              </span>
              <Badge
                variant="outline"
                className={`text-[10px] font-mono ${
                  effectivenessData.is_effective
                    ? "border-emerald-800/70 text-emerald-300"
                    : "border-amber-800/70 text-amber-300"
                }`}
              >
                {effectivenessData.is_effective ? "EFFECTIVE" : "NEEDS REVIEW"}
              </Badge>
            </div>
            <div className="text-[11px] font-mono text-zinc-400">
              Merge Readiness: {effectivenessData.merge_readiness_delta} · Fixed:{" "}
              {effectivenessData.findings_fixed.length} · Tests Added: {effectivenessData.tests_added}
            </div>
            <p className="text-[11px] text-zinc-300">{effectivenessData.remediation_summary}</p>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
