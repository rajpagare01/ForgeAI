export interface GitHubIdentityDto {
  githubUserId: number;
  githubLogin: string;
  name?: string;
  email?: string;
  avatarUrl?: string;
  profileUrl?: string;
  linkedAt?: string;
  lastSyncedAt?: string;
}

export type GitHubConnectionState =
  | "DISCONNECTED"
  | "AUTHENTICATING_GITHUB"
  | "GITHUB_CONNECTED"
  | "CHECKING_APP_INSTALLATION"
  | "INSTALLATION_REQUIRED"
  | "GITHUB_APP_INSTALLING"
  | "INSTALLATION_CALLBACK"
  | "VERIFYING_INSTALLATION"
  | "APP_INSTALLED"
  | "REPOSITORIES_READY"
  | "AUTHENTICATION_FAILED"
  | "INSTALLATION_FAILED"
  | "INSTALLATION_REJECTED"
  | "INSTALLATION_NOT_AUTHORIZED"
  | "REPOSITORY_ACCESS_UNAVAILABLE"
  | "GITHUB_UNAVAILABLE";

export interface GitHubConnectionResponse {
  githubUserConnected: boolean;
  githubUserId?: number | null;
  githubLogin?: string | null;
  githubName?: string | null;
  githubEmail?: string | null;
  githubAvatarUrl?: string | null;
  installationStatus: "ACTIVE" | "NOT_INSTALLED" | "UNAUTHORIZED" | "PENDING" | string;
  installationRequired: boolean;
  installationId?: number | null;
  repositorySelection?: string | null;
  appInstallUrl: string;
  appSlug?: string | null;
  workspaceId?: string | null;
  workspaceScope?: "PERSONAL" | "ORGANIZATION" | string;
  repositoriesAvailable: number;
  repositoriesConnected: number;
  connectionState: GitHubConnectionState;
  message?: string;
}

export interface GitHubStatusResponse {
  linked: boolean;
  identity?: GitHubIdentityDto | null;
}

export interface GitHubAppConfig {
  configured: boolean;
  clientId: string;
}

export interface User {
  id: string;
  email: string;
  fullName: string;
  username?: string;
  avatarUrl?: string;
  roles: string[];
  githubIdentity?: GitHubIdentityDto | null;
}

export interface AuthTokens {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
}

export interface AuthResponse {
  tokens: AuthTokens;
  user: User;
}

export type WorkspaceType = "PERSONAL" | "ORGANIZATION";

export interface Workspace {
  id: string;
  type: WorkspaceType;
  ownerUserId: string;
  organizationId?: string | null;
  name: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface Organization {
  id: string;
  name: string;
  slug: string;
  role: "OWNER" | "ADMIN" | "MAINTAINER" | "DEVELOPER" | "VIEWER";
  avatarUrl?: string;
  projectsCount?: number;
}

export interface Team {
  id: string;
  organizationId: string;
  name: string;
  description?: string | null;
  createdAt?: string;
  updatedAt?: string;
}


export type TaskStatus = "TODO" | "IN_PROGRESS" | "IN_REVIEW" | "DONE" | "BLOCKED";
export type TaskPriority = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type TaskType = "EPIC" | "STORY" | "TASK" | "BUG" | "CHORE";
export type SprintStatus = "PLANNED" | "ACTIVE" | "COMPLETED";
export type MilestoneStatus = "OPEN" | "COMPLETED";
export type DependencyType = "BLOCKS" | "BLOCKED_BY" | "RELATES_TO" | "DUPLICATES";

export interface ProjectLabel {
  id: string;
  projectId: string;
  name: string;
  color: string;
  createdAt?: string;
}

export interface Requirement {
  id: string;
  projectId: string;
  reqKey: string; // e.g. REQ-501
  identifier?: string;
  title: string;
  description: string;
  category: "SECURITY" | "FUNCTIONAL" | "PERFORMANCE" | "COMPLIANCE";
  status: "DRAFT" | "ACTIVE" | "COMPLETED" | "DEPRECATED" | "VERIFIED";
  version?: number;
  archivedAt?: string | null;
  createdAt: string;
  updatedAt?: string;
}

export interface Task {
  id: string;
  projectId: string;
  taskKey: string; // e.g. TASK-201
  requirementId?: string | null;
  requirementKey?: string;
  sprintId?: string | null;
  milestoneId?: string | null;
  parentTaskId?: string | null;
  subtaskTotal?: number;
  subtaskDone?: number;
  title: string;
  description: string;
  status: TaskStatus;
  priority: TaskPriority;
  taskType?: TaskType;
  startDate?: string | null;
  dueDate?: string | null;
  storyPoints?: number | null;
  estimatedHours?: number | null;
  loggedHours?: number | null;
  boardRank?: string;
  labels?: ProjectLabel[];
  assigneeId?: string | null;
  assigneeName?: string;
  assigneeRole?: string;
  assigneeAvatar?: string;
  branchName?: string;
  linkedPrNumber?: number;
  wipWarning?: string | null;
  version?: number;
  createdAt?: string;
  updatedAt: string;
}

export interface Project {
  id: string;
  workspaceId?: string;
  organizationId?: string | null;
  teamId?: string | null;
  key: string;
  name: string;
  description: string;
  status?: "ACTIVE" | "ARCHIVED" | "COMPLETED" | string;
  repositoryName?: string | null;
  repositoryUrl?: string | null;
  requirementCount: number;
  taskCount: number;
  healthScore?: number | null;
  archivedAt?: string | null;
  updatedAt: string;
}

export interface Sprint {
  id: string;
  projectId: string;
  organizationId?: string | null;
  name: string;
  goal?: string | null;
  status: SprintStatus;
  startDate?: string | null;
  endDate?: string | null;
  completedAt?: string | null;
  totalTasks?: number;
  doneTasks?: number;
  totalStoryPoints?: number;
  completedStoryPoints?: number;
  rolledOverCount?: number;
  createdAt?: string;
  updatedAt?: string;
}

export interface Milestone {
  id: string;
  projectId: string;
  organizationId?: string | null;
  title: string;
  description?: string | null;
  targetDate?: string | null;
  status: MilestoneStatus;
  createdAt?: string;
  updatedAt?: string;
}

export interface TaskDependency {
  id: string;
  projectId: string;
  sourceTaskId: string;
  sourceTaskKey?: string | null;
  sourceTaskTitle?: string | null;
  sourceTaskStatus?: TaskStatus | null;
  targetTaskId: string;
  targetTaskKey?: string | null;
  targetTaskTitle?: string | null;
  targetTaskStatus?: TaskStatus | null;
  dependencyType: DependencyType;
  createdBy?: string | null;
  createdAt?: string;
}

export interface TaskComment {
  id: string;
  taskId: string;
  projectId: string;
  authorId: string;
  authorName?: string | null;
  body: string;
  mentions: string[];
  createdAt: string;
  updatedAt: string;
}

export interface TaskWatcher {
  taskId: string;
  userId: string;
  displayName?: string | null;
  createdAt: string;
}

export interface TaskActivityLog {
  id: string;
  taskId: string;
  projectId: string;
  actorId: string;
  actorName?: string | null;
  action: string;
  fieldName?: string | null;
  oldValue?: string | null;
  newValue?: string | null;
  createdAt: string;
}

export interface TaskAttachment {
  id: string;
  taskId: string;
  projectId: string;
  uploadedBy: string;
  uploaderName?: string | null;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  downloadUrl: string;
  createdAt: string;
}

export interface WorkflowColumn {
  id: string;
  projectId: string;
  statusKey: TaskStatus;
  displayName: string;
  position: number;
  wipLimit?: number | null;
  isTerminal: boolean;
  currentCount: number;
  wipExceeded: boolean;
  updatedAt?: string;
}

export interface ProjectAnalytics {
  projectId: string;
  totalTasks: number;
  completedTasks: number;
  overdueCount: number;
  averageCycleTimeHours?: number | null;
  averageLeadTimeHours?: number | null;
  activeSprintId?: string | null;
  activeSprintName?: string | null;
  velocitySeries: Array<{
    sprintId: string;
    sprintName: string;
    status: string;
    committedPoints: number;
    completedPoints: number;
    committedTasks: number;
    completedTasks: number;
  }>;
  burndownSeries: Array<{
    date: string;
    idealRemainingPoints: number;
    actualRemainingPoints: number;
  }>;
  workloadByAssignee: Array<{
    assigneeId?: string | null;
    assigneeName: string;
    totalTasks: number;
    todoTasks: number;
    inProgressTasks: number;
    doneTasks: number;
    totalStoryPoints: number;
  }>;
  generatedAt: string;
}

export interface TaskSearchParams {
  q?: string;
  status?: TaskStatus | "";
  priority?: TaskPriority | "";
  taskType?: TaskType | "";
  assigneeId?: string;
  labelId?: string;
  sprintId?: string;
  backlogOnly?: boolean;
  milestoneId?: string;
  parentTaskId?: string;
  overdue?: boolean;
  sortBy?: string;
  sortDir?: "asc" | "desc";
  page?: number;
  size?: number;
}

export interface TaskPageResult {
  items: Task[];
  totalCount: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface ProjectBoardEvent {
  eventType: string;
  projectId: string;
  entityId?: string | null;
  taskKey?: string | null;
  status?: string | null;
  actorId?: string | null;
  payload?: Record<string, unknown>;
  timestamp?: string;
}

export interface AssignableMember {
  userId: string;
  displayName: string;
  username?: string | null;
  email?: string | null;
  role: string;
  teamRole?: string | null;
  eligible?: boolean;
}

export interface AssignableMembersResponse {
  projectId: string;
  workspaceId?: string | null;
  organizationId?: string | null;
  teamId?: string | null;
  scope?: "ORGANIZATION" | "PERSONAL" | string;
  canAssign: boolean;
  canCreateTasks?: boolean;
  members: AssignableMember[];
}

export interface Repository {
  id: string;
  workspaceId?: string;
  organizationId?: string | null;
  scope?: "ORGANIZATION" | "PERSONAL";
  name: string;
  fullName: string; // e.g. forgeai/governance-core
  defaultBranch: string;
  isPrivate: boolean | null;
  webhookInstalled: boolean;
  openPullRequestsCount: number;
  lastSyncAt: string;
  lastSyncedAt?: string | null;
  syncStatus?: "PENDING" | "SYNCED" | "SYNCING" | "STALE" | "FAILED" | "INACCESSIBLE" | "DISCONNECTED" | string;
  syncOutcome?: "COMPLETED" | "PENDING" | "FAILED" | "REJECTED" | string;
  latestObservedSha?: string | null;
  latestIndexedSha?: string | null;
  lastError?: string | null;
}

export interface BatchConnectRepositoryResult {
  id?: string | null;
  repositoryId?: string | null;
  organizationId?: string | null;
  workspaceId?: string | null;
  scope?: string | null;
  githubRepoId?: number | null;
  installationId?: number | null;
  name?: string | null;
  fullName: string;
  defaultBranch?: string | null;
  isPrivate?: boolean | null;
  syncStatus?: Repository["syncStatus"] | null;
  syncOutcome?: Repository["syncOutcome"] | null;
  lastSyncedAt?: string | null;
  lastError?: string | null;
  outcome: "CONNECTED_SYNCED" | "CONNECTED_PENDING" | "CONNECTED_SYNC_FAILED" | "REJECTED" | string;
  connected: boolean;
  httpStatus: number;
  message?: string | null;
}

export interface RepositorySyncStatusDto {
  repositoryId?: string;
  organizationId?: string | null;
  repositoryFullName?: string;
  defaultBranch?: string;
  isPrivate?: boolean | null;
  currentGithubHead?: string | null;
  indexedHead?: string | null;
  latestObservedSha?: string | null;
  latestIndexedSha?: string | null;
  syncStatus?: Repository["syncStatus"] | null;
  syncOutcome?: string | null;
  lastSyncedAt?: string | null;
  lastError?: string | null;
  retryAfterSeconds?: number | null;
  rateLimitResetAt?: string | null;
}


export interface PullRequest {
  id: string;
  repositoryId: string;
  number: number;
  title: string;
  author: string;
  headBranch: string;
  baseBranch: string;
  headSha: string;
  state: "OPEN" | "MERGED" | "CLOSED";
  testRunStatus?: "PASSED" | "FAILED" | "RUNNING";
  riskLevel?: "LOW" | "MEDIUM" | "HIGH";
  updatedAt: string;
}

export interface TestCase {
  id: string;
  name: string;
  className: string;
  status: "PASSED" | "FAILED" | "SKIPPED";
  durationSeconds: number;
  failureMessage?: string;
  stackTrace?: string;
}

export interface TestSuite {
  id: string;
  name: string;
  tests: number;
  passed: number;
  failures: number;
  skipped: number;
  durationSeconds: number;
  cases: TestCase[];
}

export interface TestRun {
  id: string;
  repositoryId?: string;
  repositoryFullName: string;
  commitSha: string;
  branch: string;
  prNumber?: number;
  runNumber?: number | null;
  workflowRunId?: number | null;
  status: "PASSED" | "FAILED" | "RUNNING" | "QUEUED" | "CANCELLED" | "SKIPPED" | "NEUTRAL" | "UNVERIFIED";
  conclusion?: string | null;
  githubRunStatus?: string | null;
  passedCount: number;
  failedCount: number;
  skippedCount: number;
  totalCount: number;
  durationMs: number;
  startedAt?: string | null;
  runTimestamp?: string | null;
  createdAt: string;
  suites?: TestSuite[];
}

export type RiskLevel = "LOW" | "MEDIUM" | "HIGH";

export interface SymbolImpact {
  name: string;
  kind: "CLASS" | "METHOD" | "ENDPOINT" | "DATABASE_SCHEMA";
  filePath: string;
  impactScore: number;
  directDependency: boolean;
}

export interface GraphEdge {
  from: string;
  to: string;
  relation: "CALLS" | "EXTENDS" | "READS" | "MUTATES";
}

export interface AnalysisAudit {
  id: string;
  pullRequestId: number;
  prTitle: string;
  commitSha: string;
  modelName: string;
  promptVersion: string;
  riskLevel: RiskLevel;
  blastRadiusScore: number; // 0-100
  summary: string;
  recommendations: string[];
  affectedSymbols: SymbolImpact[];
  graphEdges: GraphEdge[];
  createdAt: string;
}

export interface TraceabilityNode {
  requirement: {
    key: string;
    title: string;
    status: "ACTIVE" | "VERIFIED" | "DRAFT";
  };
  task: {
    id?: string;
    key: string;
    title: string;
    status: TaskStatus;
    priority: TaskPriority;
  };
  sourceControl: {
    prNumber: number;
    prTitle: string;
    commitSha: string;
    author: string;
  };
  verification: {
    testRunId: string;
    status: "PASSED" | "FAILED" | "RUNNING" | "QUEUED" | "CANCELLED" | "SKIPPED" | "NEUTRAL" | "UNVERIFIED";
    conclusion?: string | null;
    passedTests: number;
    totalTests: number;
  };
  aiBlastRadius: {
    riskLevel: RiskLevel;
    score: number;
    affectedSymbolsCount: number;
    flaggedRisks: string[];
  };
}

export interface GitHubHealth {
  configured: boolean;
  appId?: number | null;
  privateKeyPresent?: boolean;
  webhookSecretPresent?: boolean;
  status: "CONFIGURED" | "UNCONFIGURED" | "UNREACHABLE";
  totalInstallations?: number;
  activeInstallations?: number;
  quarantinedInstallations?: number;
  quarantineWarning?: string;
  httpStatus?: number;
  message?: string;
}

export interface GitHubInstallation {
  id: string;
  organizationId?: string | null;
  workspaceId?: string;
  scope?: "ORGANIZATION" | "PERSONAL";
  installationId: number;
  githubAppId?: number;
  accountId?: number;
  accountLogin: string;
  accountType: string;
  repositorySelection?: string;
  claimedByUserId?: string;
  status: "ACTIVE" | "SUSPENDED" | "DELETED" | "DISCOVERED" | "VALIDATING" | "CLAIMABLE" | "CLAIMED" | "QUARANTINED" | "REMOVED" | "DISCONNECTED";
  createdAt?: string;
  updatedAt?: string;
  lastSyncedAt?: string;
}

export interface InstallationCandidate {
  installationId: number;
  accountId?: number;
  accountLogin: string;
  accountType: string;
  repositorySelection: string;
  alreadyAssociated: boolean;
  associatedWorkspaceId?: string | null;
  status: string;
}

export interface InstallationDiscovery {
  currentInstallation: GitHubInstallation | null;
  candidates: InstallationCandidate[];
  userGitHubLogin?: string | null;
  userGitHubId?: number | null;
  gitHubConnected: boolean;
  appInstallUrl: string;
  message: string;
}

export interface ReconciliationReport {
  installationId: number;
  workspaceId: string;
  accountLogin: string;
  totalAccessible: number;
  newlyAdded: number;
  removedOrInaccessible: number;
  timestamp: string;
}

export interface AvailableRepository {
  id: number;
  installationId: number;
  name: string;
  fullName: string;
  isPrivate: boolean | null;
  defaultBranch: string;
  ownerLogin: string;
}

export type ProjectHealthStatus = "GREEN" | "AMBER" | "RED";

export interface ProjectHealth {
  status: ProjectHealthStatus;
  healthScore: number;
  totalRequirements: number;
  requirementsCompleted: number;
  requirementsAtRisk: number;
  requirementsWithoutImplementation: number;
  requirementsWithoutTests: number;
  openTasks: number;
  blockedTasks: number;
  activePrs: number;
  failingPrs: number;
  mergeReadinessBlockers: number;
  unresolvedSecurityFindings: number;
  unresolvedReliabilityFindings: number;
  activeRemediationActions: number;
  evidenceStatus?: "AVAILABLE" | "PARTIAL" | "UNAVAILABLE";
  reasons: string[];
}

export interface TraceabilityGap {
  gapType: string;
  artifactId: string;
  artifactName: string;
  severity: "CRITICAL" | "HIGH" | "MEDIUM" | "LOW";
  evidence: string;
  recommendation: string;
}

export interface RequirementHealth {
  requirementId: string;
  identifier: string;
  title: string;
  status: "NOT_STARTED" | "IN_PROGRESS" | "IMPLEMENTED" | "VALIDATED" | "AT_RISK" | "COMPLETED";
  implementationStatus: string;
  testStatus: string;
  riskStatus: string;
  traceabilityStatus: string;
  completenessScore: number;
  linkedTasksCount: number;
  linkedPrsCount: number;
  testsCount: number;
  activeRiskScore?: number;
  remediationCount: number;
}

export interface TraceabilitySpineChain {
  requirement: {
    id: string;
    identifier: string;
    title: string;
    description?: string;
    status: string;
    version: number;
  };
  tasks: Array<{
    id: string;
    taskKey: string;
    title: string;
    status: TaskStatus;
    priority: TaskPriority;
  }>;
  commits: Array<{
    id?: string;
    commitSha: string;
    message: string;
    authorName?: string;
  }>;
  pullRequests: Array<{
    id?: string;
    prNumber: number;
    title: string;
    state: string;
    headSha: string;
    isMerged?: boolean;
  }>;
  testRuns: Array<{
    id?: string;
    status: string;
    totalTests?: number;
    passedTests?: number;
    failedTests?: number;
  }>;
  testCases: Array<{
    testCaseId?: string;
    testName: string;
    classname: string;
    latestStatus: string;
  }>;
  aiAnalyses: Array<{
    id?: string;
    riskLevel?: string;
    riskScore?: number;
    summary?: string;
    mergeReadiness?: Record<string, any>;
  }>;
  remediationActions: Array<{
    id?: string;
    actionId?: string;
    title?: string;
    status?: string;
    severity?: string;
  }>;
  health?: RequirementHealth;
  gaps?: TraceabilityGap[];
}

export interface ProjectTraceabilityResponse {
  projectId: string;
  organizationId: string;
  health: ProjectHealth;
  gaps: TraceabilityGap[];
  chains: TraceabilitySpineChain[];
  repositories: Array<{
    id: string;
    repositoryId: string;
    repositoryName: string;
    createdAt: string;
    syncStatus?: string | null;
    lastSyncedAt?: string | null;
    lastError?: string | null;
  }>;
  links: Array<{
    id: string;
    sourceType: string;
    sourceId: string;
    targetType: string;
    targetId: string;
    linkOrigin: string;
    confidence: string;
    evidence?: string;
  }>;
  generatedAt: string;
}

export interface TraceabilitySnapshot {
  id: string;
  organizationId: string;
  projectId: string;
  snapshotName: string;
  prNumber?: number;
  commitSha?: string;
  repositoryId?: string;
  snapshotData: string;
  createdAt: string;
}

export interface TaskTraceabilityResponse {
  taskId: string;
  organizationId: string;
  projectId: string;
  task: Task;
  requirement?: Requirement;
  codeLinks: Array<{
    id: string;
    linkType: string;
    externalRef: string;
    repositoryId?: string;
    origin?: string;
  }>;
  commits: Array<{
    id?: string;
    commitSha: string;
    message: string;
    authorName?: string;
  }>;
  pullRequests: Array<{
    id?: string;
    prNumber: number;
    title: string;
    state: string;
    headSha: string;
    isMerged?: boolean;
  }>;
  testRuns: Array<{
    id?: string;
    status: string;
    totalTests?: number;
    passedTests?: number;
    failedTests?: number;
  }>;
  testCases: Array<{
    testCaseId?: string;
    testName: string;
    classname: string;
    latestStatus: string;
  }>;
  aiAnalyses: Array<{
    id?: string;
    riskLevel?: string;
    riskScore?: number;
    summary?: string;
    mergeReadiness?: Record<string, any>;
    securityAssessment?: Record<string, any>;
    reliabilityAssessment?: Record<string, any>;
  }>;
  remediationActions: Array<{
    id?: string;
    actionId?: string;
    title?: string;
    status?: string;
    severity?: string;
  }>;
  gaps: TraceabilityGap[];
  links: Array<{
    id: string;
    sourceType: string;
    sourceId: string;
    targetType: string;
    targetId: string;
    linkOrigin: string;
    confidence: string;
    evidence?: string;
  }>;
  evidenceStatus: string;
  health?: RequirementHealth;
  generatedAt: string;
}

// Enterprise Testing & QA Expansion Types
export type TestPriorityLevel = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type TestExecutionKind = "AUTOMATED" | "MANUAL";
export type TestPlanStatus = "DRAFT" | "ACTIVE" | "COMPLETED" | "ARCHIVED";
export type TestReportFormat =
  | "JUNIT_XML"
  | "TESTNG_XML"
  | "PLAYWRIGHT_JSON"
  | "JEST_JSON"
  | "PYTEST_JSON"
  | "ALLURE_JSON"
  | "SARIF_JSON";
export type CoverageFormat = "JACOCO_XML" | "COBERTURA_XML" | "LCOV";
export type ArtifactType =
  | "SCREENSHOT"
  | "TRACE_ZIP"
  | "HAR"
  | "CONSOLE_LOG"
  | "VIDEO"
  | "OTHER";

export interface TestStep {
  stepNumber: number;
  action: string;
  expectedResult: string;
  testData?: string;
}

export interface TestSuiteRecord {
  id: string;
  repositoryId: string;
  name: string;
  framework: string;
  description?: string;
  tags?: string[];
  priority?: TestPriorityLevel;
  executionType: TestExecutionKind;
  version?: number;
  createdAt?: string;
  updatedAt?: string;
}

export interface TestCaseRecord {
  id: string;
  suiteId: string;
  name: string;
  classname?: string;
  requirementKey?: string;
  description?: string;
  tags?: string[];
  priority?: TestPriorityLevel;
  executionType: TestExecutionKind;
  steps?: TestStep[];
  expectedResult?: string;
  version?: number;
  createdAt?: string;
  updatedAt?: string;
}

export interface TestPlan {
  id: string;
  projectId?: string;
  name: string;
  description?: string;
  targetRelease?: string;
  status: TestPlanStatus;
  createdBy?: string;
  suiteIds: string[];
  createdAt?: string;
  updatedAt?: string;
}

export interface FlakyTestSummary {
  testCaseId: string;
  testCaseName: string;
  classname?: string | null;
  requirementKey?: string | null;
  totalRunsEvaluated: number;
  flipCount: number;
  flipRate: number;
  quarantined: boolean;
  quarantineId?: string | null;
  quarantineReason?: string | null;
  quarantineExpiresAt?: string | null;
  recentStatuses?: string[];
}

export interface TestRunComparisonEntry {
  testCaseId: string;
  testCaseName: string;
  classname?: string | null;
  requirementKey?: string | null;
  category: string;
  changeType: string;
  baselineStatus?: string | null;
  currentStatus?: string | null;
  failureFingerprint?: string | null;
  errorMessage?: string | null;
  flaky: boolean;
  quarantined: boolean;
}

export interface TestRunFailureCluster {
  failureFingerprint: string;
  sampleErrorMessage?: string | null;
  count: number;
  failures: TestRunComparisonEntry[];
}

export interface TestRunComparison {
  runId: string;
  baselineRunId: string;
  summary: {
    newFailuresCount: number;
    existingFailuresCount: number;
    newlyFixedCount: number;
    flakyCount: number;
    addedOrRemovedCount: number;
    failureClustersCount: number;
  };
  newFailures: TestRunComparisonEntry[];
  existingFailures: TestRunComparisonEntry[];
  newlyFixed: TestRunComparisonEntry[];
  flaky: TestRunComparisonEntry[];
  addedOrRemoved: TestRunComparisonEntry[];
  failureClusters: TestRunFailureCluster[];
}

export interface CoverageFileEntry {
  filePath: string;
  linesCovered: number;
  linesTotal: number;
  lineCoveragePct: number;
  branchCoveragePct: number;
  methodCoveragePct: number;
}

export interface CoverageReport {
  id: string;
  testRunId: string;
  repositoryId: string;
  commitSha: string;
  branch?: string | null;
  format: CoverageFormat;
  lineCoveragePct: number;
  branchCoveragePct: number;
  methodCoveragePct: number;
  linesCovered: number;
  linesTotal: number;
  fileBreakdown: CoverageFileEntry[];
  createdAt: string;
}

export interface CoverageTrendPoint {
  coverageReportId: string;
  testRunId: string;
  repositoryId: string;
  commitSha: string;
  branch?: string | null;
  format: CoverageFormat;
  lineCoveragePct: number;
  branchCoveragePct: number;
  methodCoveragePct: number;
  linesCovered: number;
  linesTotal: number;
  createdAt: string;
}

export interface QualityGatePolicy {
  id: string;
  projectId?: string | null;
  name: string;
  minPassRatePct?: number | null;
  minLineCoveragePct?: number | null;
  maxCoverageDropPct?: number | null;
  failOnNewRegressions: boolean;
  ignoreQuarantinedFlaky: boolean;
  active: boolean;
  createdAt?: string;
  updatedAt?: string;
}

export interface QualityGateRuleViolation {
  rule: string;
  actualValue: string;
  thresholdValue: string;
  message: string;
}

export interface QualityGateEvaluation {
  runId: string;
  policyId?: string | null;
  policyName: string;
  status: "PASSED" | "FAILED";
  rawPassRatePct: number;
  effectivePassRatePct: number;
  totalTests: number;
  passedTests: number;
  effectiveFailedTests: number;
  ignoredQuarantinedFailures: number;
  lineCoveragePct?: number | null;
  coverageDeltaPct?: number | null;
  violations: QualityGateRuleViolation[];
  evaluatedAt: string;
}

export interface TestResultArtifact {
  id: string;
  testRunId: string;
  testResultId: string;
  artifactType: ArtifactType;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  createdAt: string;
}

export interface TestAnalyticsTrends {
  days: number;
  totalRuns: number;
  avgRunDurationMs: number;
  overallPassRatePct: number;
  mttfHours: number;
  mttfMs: number;
  resolvedBreakagesCount: number;
  dailyTrends: Array<{
    date: string;
    totalRuns: number;
    passedRuns: number;
    failedRuns: number;
    totalTests: number;
    passedTests: number;
    passRatePct: number;
    avgDurationMs: number;
  }>;
  topFailingRequirements: Array<{
    requirementKey: string;
    failedCount: number;
    totalExecutions: number;
    failureRatePct: number;
  }>;
}

export interface DurationRegressionEntry {
  testCaseId: string;
  testCaseName: string;
  classname?: string | null;
  latestRunId: string;
  latestDurationMs: number;
  historicalP95Ms: number;
  slowdownRatio: number;
  sampleCount: number;
}

// Enterprise IAM, Organization, Teams, RBAC & Profile
export interface OrganizationMember {
  membershipId: string;
  userId: string;
  username: string;
  email: string;
  role: string;
  status: string;
}

export interface OrganizationInvitation {
  id: string;
  organizationId: string;
  email: string;
  roleId: string;
  invitedBy: string;
  status: "PENDING" | "ACCEPTED" | "CANCELLED" | "EXPIRED";
  expiresAt: string;
  createdAt: string;
  token?: string | null;
}

export interface OrganizationMembershipRecord {
  id?: string;
  organizationId: string;
  userId: string;
  roleId: string;
  status: string;
}

export interface TeamMembershipRecord {
  id: string;
  teamId: string;
  userId: string;
  roleId: string;
  status: string;
  createdAt?: string;
  updatedAt?: string;
}

export type RoleScope = "SYSTEM" | "ORGANIZATION" | "TEAM";

export interface PermissionRecord {
  id: string;
  resource: string;
  action: string;
  code: string;
  description?: string | null;
}

export interface RoleRecord {
  id: string;
  organizationId?: string | null;
  name: string;
  description?: string | null;
  scope: RoleScope;
  systemDefined: boolean;
  permissions: PermissionRecord[];
  createdAt?: string;
  updatedAt?: string;
}

export interface UserProfile {
  id: string;
  email: string;
  username: string;
  firstName: string;
  lastName: string;
  status: string;
  emailVerified: boolean;
  pendingEmail?: string | null;
  createdAt?: string;
  updatedAt?: string;
}

// Testing Retention, Batch Ingestion & Requirement Traceability
export interface TestRetentionPolicy {
  id?: string;
  workspaceId: string;
  organizationId?: string | null;
  scope: string;
  retainDays: number;
  retainArtifactsDays: number;
  updatedAt?: string;
}

export interface BatchTestResultItemInput {
  suiteName?: string;
  testName: string;
  classname?: string;
  requirementKey?: string;
  status: "PASSED" | "FAILED" | "SKIPPED" | "BLOCKED";
  durationMs?: number;
  errorMessage?: string;
  stackTrace?: string;
  attemptNumber?: number;
}

export interface BatchTestResultsResponse {
  status: string;
  runId: string;
  ingestedCount: number;
}

export interface RequirementTestTraceEntry {
  testCaseId: string;
  testName: string;
  classname?: string | null;
  latestStatus?: string | null;
}

export interface RequirementTestTraceResponse {
  requirementKey: string;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  tests: RequirementTestTraceEntry[];
}

// AI Indexing, Analysis Drilldowns & Cross-Repo Impact
export interface AiIndexFileInput {
  file_path: string;
  content?: string | null;
  status?: string;
}

export interface AiIndexEnqueueResponse {
  status: string;
  repository_id: string;
  commit_sha: string;
  files_enqueued: number;
  job_id?: string | null;
}

export interface AiPushSyncRequest {
  repository_id: string;
  commit_sha: string;
  ref?: string;
  files: AiIndexFileInput[];
  author_name?: string;
  author_email?: string;
  commit_message?: string;
  generate_docs?: boolean;
}

export interface AiPushSyncResponse {
  status: string;
  repository_id: string;
  commit_sha: string;
  files_processed: number;
  files_deactivated?: number;
  chunks_indexed: number;
  cache_hits: number;
  edges_indexed: number;
  commit_report_id?: string | null;
  commit_status?: string | null;
  secrets_detected?: number;
  alert_sent?: boolean;
  alert_status?: string | null;
  system_design_doc_id?: string | null;
  job_id?: string | null;
  [key: string]: unknown;
}

export interface AiIndexJobStatus {
  id: string;
  organization_id: string;
  repository_id: string;
  commit_sha: string;
  status: string;
  attempt_count: number;
  max_attempts: number;
  last_error?: string | null;
  files_count: number;
  created_at: string;
  updated_at: string;
  started_at?: string | null;
  completed_at?: string | null;
}

export interface AiEngineeringActionRecord {
  id: string;
  action_id: string;
  analysis_id?: string | null;
  organization_id: string;
  repository_id: string;
  pr_number: number;
  commit_sha: string;
  action_type: string;
  title: string;
  description: string;
  reason: string;
  severity: string;
  confidence: string;
  evidence: string;
  affected_files: string[];
  affected_symbols: string[];
  status: string;
  source_finding_id?: string | null;
  source_finding_type?: string | null;
  created_at: string;
  updated_at: string;
}

export interface AiAnalysisFinding {
  id?: string;
  title?: string;
  severity?: string;
  category?: string;
  rule_id?: string;
  file_path?: string;
  line_number?: number;
  description?: string;
  remediation?: string;
  redacted_evidence?: string;
  evidence?: string;
  failure_scenario?: string;
  is_blocker?: boolean;
  confidence?: string;
  [key: string]: unknown;
}

export interface AiSecurityAnalysisDetail {
  analysis_id: string;
  organization_id?: string;
  security_status?: string;
  evidence_status?: string;
  security_risk_score?: number;
  critical_count?: number;
  high_count?: number;
  medium_count?: number;
  low_count?: number;
  summary?: string;
  findings?: AiAnalysisFinding[];
}

export interface AiReliabilityAnalysisDetail {
  analysis_id: string;
  organization_id?: string;
  reliability_status?: string;
  evidence_status?: string;
  reliability_risk_score?: number;
  critical_count?: number;
  high_count?: number;
  medium_count?: number;
  low_count?: number;
  summary?: string;
  findings?: AiAnalysisFinding[];
}

export interface AiMergeReadinessDetail {
  analysis_id: string;
  organization_id?: string;
  entity_id?: string;
  merge_readiness: {
    decision?: string;
    readiness_score?: number;
    confidence?: string;
    blocking_reasons?: string[];
    warnings?: string[];
    required_actions?: string[];
    required_checks?: Array<Record<string, unknown>>;
    security_status?: string;
    reliability_status?: string;
    unified_risk_score?: number;
  } | null;
  review_findings?: Array<Record<string, unknown>>;
  risk_level?: string;
  risk_score?: number;
  created_at?: string;
}

export interface AiTestImpactDetail {
  analysis_id: string;
  organization_id?: string;
  entity_id?: string;
  risk_level?: string;
  risk_score?: number;
  confidence?: string;
  confidence_rationale?: string;
  must_run?: Array<Record<string, unknown>>;
  should_run?: Array<Record<string, unknown>>;
  optional?: Array<Record<string, unknown>>;
  coverage_summary?: Record<string, unknown>;
}

export interface AiPatchProposalDetail {
  id?: string;
  action_id: string;
  target_file: string;
  target_symbol?: string;
  original_context?: string;
  proposed_replacement?: string;
  unified_diff: string;
  rationale?: string;
  source_finding?: string;
  confidence?: string;
  status?: string;
  created_at?: string;
}

export interface AiRemediationEffectivenessDetail {
  id?: string;
  action_id: string;
  before_risk_score: number;
  after_risk_score: number;
  risk_delta: number;
  before_merge_readiness?: string;
  after_merge_readiness?: string;
  merge_readiness_delta: string;
  findings_fixed: string[];
  findings_persisted: string[];
  new_findings_introduced: string[];
  tests_added: number;
  tests_passed: boolean;
  is_effective: boolean;
  remediation_summary: string;
  created_at?: string;
}

export interface AiDownstreamImpactItem {
  repository_id: string;
  repository_name: string;
  dependency_type: string;
  dependency_confidence: string;
  evidence_type: string;
  contract_status: string;
  ci_status?: string | null;
  ci_conclusion?: string | null;
  depth: number;
  provenance_path?: string[];
}

export interface AiDistributedImpactResponse {
  distributed_risk_score: number;
  distributed_risk_level: string;
  combined_risk_score: number;
  combined_risk_level: string;
  direct_downstream_count: number;
  transitive_downstream_count: number;
  max_cross_repo_depth: number;
  contract_status: string;
  contract_rationale?: string | null;
  downstream_impacts: AiDownstreamImpactItem[];
  distributed_risk_factors?: Array<Record<string, unknown>>;
}

export interface AiRepositoryDependencyRecord {
  id: string;
  organization_id: string;
  source_repository_id: string;
  target_repository_id: string;
  source_repository_name?: string | null;
  target_repository_name?: string | null;
  dependency_type: string;
  evidence_type: string;
  confidence: string;
  source_reference?: string | null;
  target_reference?: string | null;
  current_state: string;
  evidence?: Array<{
    id?: string;
    evidence_kind?: string;
    file_path?: string;
    excerpt?: string | null;
    commit_sha?: string | null;
  }>;
}





