"use client";

import React, { useState, useEffect, useCallback } from "react";
import {
  TestCaseRecord,
  TestExecutionKind,
  TestPlan,
  TestPlanStatus,
  TestPriorityLevel,
  TestRun,
  TestStep,
  TestSuiteRecord,
} from "@/types";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  ClipboardList,
  FolderKanban,
  ListChecks,
  Loader2,
  Play,
  Plus,
  Trash2,
  CheckCircle2,
  XCircle,
  Ban,
  SkipForward,
  Archive,
} from "lucide-react";

interface Props {
  workspaceId: string;
  repositories: Array<{ id: string; fullName: string; name: string }>;
  onRunLaunched?: (run: TestRun) => void;
  onNotify?: (message: string) => void;
}

interface ManualCaseResultRow {
  testCaseId: string;
  name?: string;
  testCaseName?: string;
  status: "PASSED" | "FAILED" | "BLOCKED" | "SKIPPED";
  notes?: string;
}

export const TestPlanAndCaseManager: React.FC<Props> = ({
  workspaceId,
  repositories,
  onRunLaunched,
  onNotify,
}) => {
  const [suites, setSuites] = useState<TestSuiteRecord[]>([]);
  const [cases, setCases] = useState<TestCaseRecord[]>([]);
  const [plans, setPlans] = useState<TestPlan[]>([]);
  const [selectedSuiteId, setSelectedSuiteId] = useState<string>("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Suite form
  const [suiteName, setSuiteName] = useState("");
  const [suiteRepoId, setSuiteRepoId] = useState(repositories[0]?.id || "");
  const [suiteExecType, setSuiteExecType] = useState<TestExecutionKind>("MANUAL");
  const [suitePriority, setSuitePriority] = useState<TestPriorityLevel>("MEDIUM");
  const [savingSuite, setSavingSuite] = useState(false);

  // Case form
  const [caseName, setCaseName] = useState("");
  const [caseRequirementKey, setCaseRequirementKey] = useState("");
  const [casePriority, setCasePriority] = useState<TestPriorityLevel>("MEDIUM");
  const [caseExpectedResult, setCaseExpectedResult] = useState("");
  const [caseStepsText, setCaseStepsText] = useState("Navigate to screen | Screen renders\nSubmit valid form | Record created");
  const [savingCase, setSavingCase] = useState(false);

  // Plan form
  const [planName, setPlanName] = useState("");
  const [planRelease, setPlanRelease] = useState("v1.0.0");
  const [planStatus, setPlanStatus] = useState<TestPlanStatus>("ACTIVE");
  const [planSuiteIds, setPlanSuiteIds] = useState<string[]>([]);
  const [savingPlan, setSavingPlan] = useState(false);

  // Active manual run checklist
  const [activeManualRun, setActiveManualRun] = useState<TestRun | null>(null);
  const [manualRows, setManualRows] = useState<ManualCaseResultRow[]>([]);
  const [manualNotes, setManualNotes] = useState<Record<string, string>>({});
  const [submittingManual, setSubmittingManual] = useState(false);

  useEffect(() => {
    if (repositories.length > 0 && !suiteRepoId) {
      setSuiteRepoId(repositories[0].id);
    }
  }, [repositories, suiteRepoId]);

  const loadAuthoringData = useCallback(async () => {
    if (!workspaceId) return;
    setLoading(true);
    setError(null);
    try {
      const [suitesData, plansData] = await Promise.all([
        apiClient.listTestSuites<TestSuiteRecord[]>(),
        apiClient.listTestPlans<TestPlan[]>(),
      ]);
      const suiteList = Array.isArray(suitesData) ? suitesData : [];
      setSuites(suiteList);
      setPlans(Array.isArray(plansData) ? plansData : []);

      const activeSuite =
        selectedSuiteId && suiteList.some((s) => s.id === selectedSuiteId)
          ? selectedSuiteId
          : suiteList[0]?.id || "";
      setSelectedSuiteId(activeSuite);

      if (activeSuite) {
        const casesData = await apiClient.listTestCases<TestCaseRecord[]>({ suiteId: activeSuite });
        setCases(Array.isArray(casesData) ? casesData : []);
      } else {
        setCases([]);
      }
    } catch (err) {
      setError(formatUserError(err, "Failed to load test authoring workspace."));
    } finally {
      setLoading(false);
    }
  }, [workspaceId, selectedSuiteId]);

  useEffect(() => {
    loadAuthoringData();
  }, [loadAuthoringData]);

  const handleSelectSuite = async (suiteId: string) => {
    setSelectedSuiteId(suiteId);
    if (!suiteId) {
      setCases([]);
      return;
    }
    try {
      const casesData = await apiClient.listTestCases<TestCaseRecord[]>({ suiteId });
      setCases(Array.isArray(casesData) ? casesData : []);
    } catch (err) {
      setError(formatUserError(err, "Failed to load test cases for suite."));
    }
  };

  const handleCreateSuite = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!suiteName.trim() || !suiteRepoId) return;
    setSavingSuite(true);
    setError(null);
    try {
      const created = await apiClient.createTestSuite<TestSuiteRecord>({
        repositoryId: suiteRepoId,
        name: suiteName.trim(),
        framework: suiteExecType === "MANUAL" ? "MANUAL" : "JUNIT",
        executionType: suiteExecType,
        priority: suitePriority,
      });
      setSuiteName("");
      setSelectedSuiteId(created.id);
      await loadAuthoringData();
      onNotify?.(`Created suite "${created.name}".`);
    } catch (err) {
      setError(formatUserError(err, "Unable to create test suite."));
    } finally {
      setSavingSuite(false);
    }
  };

  const handleArchiveSuite = async (suiteId: string) => {
    try {
      await apiClient.deleteTestSuite(suiteId);
      if (selectedSuiteId === suiteId) setSelectedSuiteId("");
      await loadAuthoringData();
      onNotify?.("Archived test suite.");
    } catch (err) {
      setError(formatUserError(err, "Unable to archive test suite."));
    }
  };

  const handleCreateCase = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedSuiteId || !caseName.trim()) return;
    setSavingCase(true);
    setError(null);
    try {
      const steps: TestStep[] = caseStepsText
        .split("\n")
        .map((line) => line.trim())
        .filter(Boolean)
        .map((line, index) => {
          const [action, expectedResult] = line.split("|").map((s) => s.trim());
          return {
            stepNumber: index + 1,
            action: action || line,
            expectedResult: expectedResult || "Step succeeds",
          };
        });

      await apiClient.createTestCase<TestCaseRecord>({
        suiteId: selectedSuiteId,
        name: caseName.trim(),
        requirementKey: caseRequirementKey.trim() || undefined,
        priority: casePriority,
        executionType: "MANUAL",
        steps,
        expectedResult: caseExpectedResult.trim() || undefined,
      });
      setCaseName("");
      setCaseRequirementKey("");
      setCaseExpectedResult("");
      await handleSelectSuite(selectedSuiteId);
      onNotify?.("Added manual/authored test case.");
    } catch (err) {
      setError(formatUserError(err, "Unable to create test case."));
    } finally {
      setSavingCase(false);
    }
  };

  const handleArchiveCase = async (caseId: string) => {
    try {
      await apiClient.deleteTestCase(caseId);
      await handleSelectSuite(selectedSuiteId);
      onNotify?.("Archived test case.");
    } catch (err) {
      setError(formatUserError(err, "Unable to archive test case."));
    }
  };

  const handleCreatePlan = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!planName.trim()) return;
    setSavingPlan(true);
    setError(null);
    try {
      const created = await apiClient.createTestPlan<TestPlan>({
        name: planName.trim(),
        targetRelease: planRelease.trim() || undefined,
        status: planStatus,
        suiteIds: planSuiteIds,
      });
      setPlanName("");
      await loadAuthoringData();
      onNotify?.(`Created test plan "${created.name}".`);
    } catch (err) {
      setError(formatUserError(err, "Unable to create test plan."));
    } finally {
      setSavingPlan(false);
    }
  };

  const handleLaunchPlanRun = async (plan: TestPlan) => {
    setError(null);
    try {
      const run = await apiClient.launchTestPlanRun<TestRun>(plan.id, {
        repositoryId: repositories[0]?.id,
        executionMode: "MANUAL",
      });
      setActiveManualRun(run);
      const res = await apiClient.getTestResultsFiltered<ManualCaseResultRow>(run.id);
      setManualRows(res.items);
      onRunLaunched?.(run);
      onNotify?.(`Launched manual execution run for "${plan.name}".`);
    } catch (err) {
      setError(formatUserError(err, "Unable to launch test plan run."));
    }
  };

  const handleRecordSingleManualStatus = async (
    testCaseId: string,
    status: "PASSED" | "FAILED" | "BLOCKED" | "SKIPPED"
  ) => {
    if (!activeManualRun) return;
    setSubmittingManual(true);
    setError(null);
    try {
      await apiClient.recordManualTestResults(activeManualRun.id, {
        completeRun: false,
        results: [
          {
            testCaseId,
            status,
            notes: manualNotes[testCaseId] || "",
          },
        ],
      });
      setManualRows((prev) =>
        prev.map((row) => (row.testCaseId === testCaseId ? { ...row, status } : row))
      );
      onNotify?.(`Recorded manual status ${status}.`);
    } catch (err) {
      setError(formatUserError(err, "Failed to update manual test status."));
    } finally {
      setSubmittingManual(false);
    }
  };

  const handleCompleteManualRun = async () => {
    if (!activeManualRun) return;
    setSubmittingManual(true);
    setError(null);
    try {
      const updatedRun = await apiClient.post<TestRun>(
        `/api/v1/test-runs/${activeManualRun.id}/complete`
      );
      setActiveManualRun(null);
      setManualRows([]);
      onRunLaunched?.(updatedRun);
      onNotify?.(`Finalized manual run (${updatedRun.status}).`);
    } catch (err) {
      setError(formatUserError(err, "Unable to complete manual run."));
    } finally {
      setSubmittingManual(false);
    }
  };

  return (
    <div className="space-y-4">
      {error && (
        <div className="rounded-md border border-rose-900/60 bg-rose-950/20 p-3 text-xs text-rose-300">
          {error}
        </div>
      )}

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
        {/* Suites Panel */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <FolderKanban className="h-4 w-4 text-zinc-400" />
              Test Suites ({suites.length})
            </CardTitle>
            <CardDescription className="text-xs">
              Organize manual UAT & automated suites
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <form onSubmit={handleCreateSuite} className="space-y-2">
              <Input
                placeholder="New suite name..."
                value={suiteName}
                onChange={(e) => setSuiteName(e.target.value)}
                required
              />
              <div className="grid grid-cols-2 gap-2">
                <select
                  aria-label="Suite Repository"
                  value={suiteRepoId}
                  onChange={(e) => setSuiteRepoId(e.target.value)}
                  className="bg-[#09090B] border border-[#26262C] rounded-md px-2 py-1.5 text-xs text-zinc-200"
                >
                  {repositories.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.fullName}
                    </option>
                  ))}
                </select>
                <select
                  aria-label="Suite Execution Type"
                  value={suiteExecType}
                  onChange={(e) => setSuiteExecType(e.target.value as TestExecutionKind)}
                  className="bg-[#09090B] border border-[#26262C] rounded-md px-2 py-1.5 text-xs text-zinc-200"
                >
                  <option value="MANUAL">MANUAL</option>
                  <option value="AUTOMATED">AUTOMATED</option>
                </select>
              </div>
              <div className="flex items-center gap-2">
                <select
                  aria-label="Suite Priority"
                  value={suitePriority}
                  onChange={(e) => setSuitePriority(e.target.value as TestPriorityLevel)}
                  className="bg-[#09090B] border border-[#26262C] rounded-md px-2 py-1.5 text-xs text-zinc-200"
                >
                  <option value="CRITICAL">CRITICAL</option>
                  <option value="HIGH">HIGH</option>
                  <option value="MEDIUM">MEDIUM</option>
                  <option value="LOW">LOW</option>
                </select>
                <Button type="submit" size="sm" disabled={savingSuite || !suiteRepoId} className="flex-1 h-8 text-xs">
                  {savingSuite ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : <Plus className="h-3 w-3 mr-1" />}
                  Add Suite
                </Button>
              </div>
            </form>

            <div className="space-y-1.5 max-h-64 overflow-y-auto">
              {loading && suites.length === 0 ? (
                <div className="text-xs text-zinc-500 py-4 text-center">Loading suites...</div>
              ) : suites.length === 0 ? (
                <div className="text-xs text-zinc-500 py-4 text-center">No suites authored yet.</div>
              ) : (
                suites.map((s) => (
                  <div
                    key={s.id}
                    onClick={() => handleSelectSuite(s.id)}
                    className={`flex items-center justify-between p-2 rounded-md border cursor-pointer text-xs ${
                      selectedSuiteId === s.id
                        ? "border-emerald-700/70 bg-emerald-950/20 text-zinc-100"
                        : "border-[#1C1C21] bg-[#141418] text-zinc-300 hover:border-zinc-700"
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="font-medium truncate">{s.name}</div>
                      <div className="text-[10px] text-zinc-500 font-mono">
                        {s.executionType} · {s.priority || "MEDIUM"}
                      </div>
                    </div>
                    <Button
                      type="button"
                      variant="ghost"
                      size="sm"
                      onClick={(ev) => {
                        ev.stopPropagation();
                        handleArchiveSuite(s.id);
                      }}
                      className="h-6 w-6 p-0 text-zinc-500 hover:text-rose-400"
                    >
                      <Archive className="h-3 w-3" />
                    </Button>
                  </div>
                ))
              )}
            </div>
          </CardContent>
        </Card>

        {/* Cases Panel */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <ListChecks className="h-4 w-4 text-zinc-400" />
              Test Cases ({cases.length})
            </CardTitle>
            <CardDescription className="text-xs">
              Steps, priority & requirement linking
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <form onSubmit={handleCreateCase} className="space-y-2">
              <Input
                placeholder="Test case title..."
                value={caseName}
                onChange={(e) => setCaseName(e.target.value)}
                disabled={!selectedSuiteId}
                required
              />
              <div className="grid grid-cols-2 gap-2">
                <Input
                  placeholder="REQ-101 (optional)"
                  value={caseRequirementKey}
                  onChange={(e) => setCaseRequirementKey(e.target.value)}
                  disabled={!selectedSuiteId}
                />
                <select
                  aria-label="Case Priority"
                  value={casePriority}
                  onChange={(e) => setCasePriority(e.target.value as TestPriorityLevel)}
                  className="bg-[#09090B] border border-[#26262C] rounded-md px-2 py-1.5 text-xs text-zinc-200"
                >
                  <option value="CRITICAL">CRITICAL</option>
                  <option value="HIGH">HIGH</option>
                  <option value="MEDIUM">MEDIUM</option>
                  <option value="LOW">LOW</option>
                </select>
              </div>
              <textarea
                value={caseStepsText}
                onChange={(e) => setCaseStepsText(e.target.value)}
                rows={2}
                placeholder="Step Action | Expected Result (one per line)"
                className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-2 text-[11px] font-mono text-zinc-300"
              />
              <div className="flex items-center gap-2">
                <Input
                  placeholder="Overall expected result"
                  value={caseExpectedResult}
                  onChange={(e) => setCaseExpectedResult(e.target.value)}
                  disabled={!selectedSuiteId}
                />
                <Button type="submit" size="sm" disabled={savingCase || !selectedSuiteId} className="h-8 text-xs shrink-0">
                  {savingCase ? <Loader2 className="h-3 w-3 animate-spin" /> : "Add Case"}
                </Button>
              </div>
            </form>

            <div className="space-y-1.5 max-h-56 overflow-y-auto">
              {cases.map((tc) => (
                <div
                  key={tc.id}
                  className="flex items-center justify-between p-2 rounded-md border border-[#1C1C21] bg-[#141418] text-xs"
                >
                  <div className="min-w-0">
                    <div className="font-mono text-zinc-200 truncate">{tc.name}</div>
                    <div className="text-[10px] text-zinc-500 flex items-center gap-2">
                      <span>{tc.priority || "MEDIUM"}</span>
                      {tc.requirementKey && (
                        <Badge variant="outline" className="text-[9px] px-1 py-0 text-emerald-300 border-emerald-900">
                          {tc.requirementKey}
                        </Badge>
                      )}
                      {tc.steps && tc.steps.length > 0 && <span>{tc.steps.length} steps</span>}
                    </div>
                  </div>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    onClick={() => handleArchiveCase(tc.id)}
                    className="h-6 w-6 p-0 text-zinc-500 hover:text-rose-400"
                  >
                    <Trash2 className="h-3 w-3" />
                  </Button>
                </div>
              ))}
            </div>
          </CardContent>
        </Card>

        {/* Test Plans Panel */}
        <Card className="border-[#1C1C21] bg-[#0E0E11]">
          <CardHeader className="pb-3">
            <CardTitle className="text-sm flex items-center gap-2 text-zinc-100">
              <ClipboardList className="h-4 w-4 text-zinc-400" />
              Test Plans & Release Runs ({plans.length})
            </CardTitle>
            <CardDescription className="text-xs">
              Bundle suites and launch manual runs
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-3">
            <form onSubmit={handleCreatePlan} className="space-y-2">
              <Input
                placeholder="Test plan name (e.g. v2.1 Signoff)"
                value={planName}
                onChange={(e) => setPlanName(e.target.value)}
                required
              />
              <div className="grid grid-cols-2 gap-2">
                <Input
                  placeholder="Target release"
                  value={planRelease}
                  onChange={(e) => setPlanRelease(e.target.value)}
                />
                <select
                  aria-label="Test Plan Status"
                  value={planStatus}
                  onChange={(e) => setPlanStatus(e.target.value as TestPlanStatus)}
                  className="bg-[#09090B] border border-[#26262C] rounded-md px-2 py-1.5 text-xs text-zinc-200"
                >
                  <option value="DRAFT">DRAFT</option>
                  <option value="ACTIVE">ACTIVE</option>
                  <option value="COMPLETED">COMPLETED</option>
                </select>
              </div>
              {suites.length > 0 && (
                <div className="max-h-20 overflow-y-auto rounded border border-[#1C1C21] bg-[#09090B] p-2 space-y-1">
                  {suites.map((s) => (
                    <label key={s.id} className="flex items-center gap-2 text-[11px] text-zinc-300 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={planSuiteIds.includes(s.id)}
                        onChange={(e) =>
                          setPlanSuiteIds((prev) =>
                            e.target.checked ? [...prev, s.id] : prev.filter((id) => id !== s.id)
                          )
                        }
                      />
                      <span className="truncate">{s.name}</span>
                    </label>
                  ))}
                </div>
              )}
              <Button type="submit" size="sm" disabled={savingPlan} className="w-full h-8 text-xs">
                {savingPlan ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : <Plus className="h-3 w-3 mr-1" />}
                Create Test Plan
              </Button>
            </form>

            <div className="space-y-1.5 max-h-48 overflow-y-auto">
              {plans.map((p) => (
                <div
                  key={p.id}
                  className="p-2.5 rounded-md border border-[#1C1C21] bg-[#141418] text-xs flex items-center justify-between gap-2"
                >
                  <div className="min-w-0">
                    <div className="font-medium text-zinc-200 truncate">{p.name}</div>
                    <div className="text-[10px] text-zinc-500 font-mono">
                      {p.status} · {p.targetRelease || "Unscheduled"} · {p.suiteIds?.length || 0} suite(s)
                    </div>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => handleLaunchPlanRun(p)}
                    className="h-7 text-[11px] gap-1 border-emerald-800/60 text-emerald-300 shrink-0"
                  >
                    <Play className="h-3 w-3" /> Launch
                  </Button>
                </div>
              ))}
            </div>
          </CardContent>
        </Card>
      </div>

      {/* Active Manual Execution Checklist */}
      {activeManualRun && (
        <Card className="border-emerald-900/50 bg-[#0E0E11]">
          <CardHeader className="pb-2">
            <div className="flex items-center justify-between">
              <div>
                <CardTitle className="text-sm text-emerald-300">
                  Manual Execution Checklist — Run {activeManualRun.id.slice(0, 8)}
                </CardTitle>
                <CardDescription className="text-xs">
                  Record PASSED, FAILED, BLOCKED, or SKIPPED for each test case and finalize the run.
                </CardDescription>
              </div>
              <Button
                type="button"
                size="sm"
                onClick={handleCompleteManualRun}
                disabled={submittingManual}
                className="h-8 text-xs bg-emerald-600 hover:bg-emerald-500 text-white"
              >
                {submittingManual ? <Loader2 className="h-3 w-3 animate-spin mr-1" /> : null}
                Complete Manual Run
              </Button>
            </div>
          </CardHeader>
          <CardContent className="space-y-2">
            {manualRows.length === 0 ? (
              <div className="text-xs text-zinc-500 py-3">
                No test cases seeded in this plan&apos;s suites.
              </div>
            ) : (
              manualRows.map((row) => (
                <div
                  key={row.testCaseId}
                  className="p-2.5 rounded border border-[#1C1C21] bg-[#141418] flex flex-col md:flex-row md:items-center justify-between gap-2 text-xs"
                >
                  <div className="space-y-1 min-w-0 flex-1">
                    <div className="font-mono text-zinc-200">{row.testCaseName || row.name || row.testCaseId}</div>
                    <Input
                      placeholder="Execution notes..."
                      value={manualNotes[row.testCaseId] ?? row.notes ?? ""}
                      onChange={(e) =>
                        setManualNotes((prev) => ({ ...prev, [row.testCaseId]: e.target.value }))
                      }
                      className="h-7 text-[11px]"
                    />
                  </div>
                  <div className="flex items-center gap-1.5 shrink-0">
                    <Badge variant="outline" className="text-[10px] font-mono mr-1">
                      {row.status}
                    </Badge>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      onClick={() => handleRecordSingleManualStatus(row.testCaseId, "PASSED")}
                      className="h-7 px-2 text-[11px] border-emerald-800/60 text-emerald-300"
                    >
                      <CheckCircle2 className="h-3 w-3 mr-1" /> Pass
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      onClick={() => handleRecordSingleManualStatus(row.testCaseId, "FAILED")}
                      className="h-7 px-2 text-[11px] border-rose-800/60 text-rose-300"
                    >
                      <XCircle className="h-3 w-3 mr-1" /> Fail
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      onClick={() => handleRecordSingleManualStatus(row.testCaseId, "BLOCKED")}
                      className="h-7 px-2 text-[11px] border-amber-800/60 text-amber-300"
                    >
                      <Ban className="h-3 w-3 mr-1" /> Block
                    </Button>
                    <Button
                      type="button"
                      size="sm"
                      variant="outline"
                      onClick={() => handleRecordSingleManualStatus(row.testCaseId, "SKIPPED")}
                      className="h-7 px-2 text-[11px] border-zinc-700 text-zinc-300"
                    >
                      <SkipForward className="h-3 w-3 mr-1" /> Skip
                    </Button>
                  </div>
                </div>
              ))
            )}
          </CardContent>
        </Card>
      )}
    </div>
  );
};
