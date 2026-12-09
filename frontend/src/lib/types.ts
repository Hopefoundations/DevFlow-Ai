// TypeScript mirrors of the backend DTOs (backend/src/main/java/com/devflow/**/dto).

export type UUID = string;
export type WorkspaceRole = 'VIEWER' | 'MEMBER' | 'ADMIN' | 'OWNER';
export type TaskStatus = 'BACKLOG' | 'TODO' | 'IN_PROGRESS' | 'IN_REVIEW' | 'DONE';
export type TaskPriority = 'LOW' | 'MEDIUM' | 'HIGH' | 'URGENT';
export type ProjectStatus = 'PLANNED' | 'ACTIVE' | 'ON_HOLD' | 'COMPLETED' | 'ARCHIVED';
export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
export type BodyType = 'NONE' | 'JSON' | 'TEXT';
export type WebhookEventStatus = 'RECEIVED' | 'PROCESSING' | 'PROCESSED' | 'FAILED' | 'REJECTED';
export type SignatureScheme = 'DEVFLOW_HMAC_SHA256' | 'GITHUB_HMAC_SHA256';
export type AiProvider = 'ANTHROPIC' | 'OPENAI_COMPATIBLE';
export type AiMode = 'GENERAL' | 'HTTP_ERROR' | 'API_ANALYSIS' | 'STACK_TRACE' | 'LOG_SUMMARY' | 'DOCS_EXPLAIN' | 'GENERATE_REQUEST';

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path?: string;
  fieldErrors?: Record<string, string>;
}

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export interface UserSummary { id: UUID; email: string; displayName: string }
export interface User { id: UUID; email: string; displayName: string; roles: string[]; createdAt: string }
export interface AuthResponse { accessToken: string; tokenType: string; expiresIn: number; user: User }

export interface Workspace {
  id: UUID; name: string; description?: string; owner: UserSummary; myRole: WorkspaceRole;
  memberCount: number; createdAt: string; updatedAt: string;
}
export interface Member { id: UUID; user: UserSummary; role: WorkspaceRole; joinedAt: string }

export interface Activity {
  id: UUID; projectId?: UUID; actor?: UserSummary; action: string; entityType: string;
  entityId?: UUID; summary: string; createdAt: string;
}

export interface Project {
  id: UUID; workspaceId: UUID; name: string; description?: string; status: ProjectStatus;
  createdBy?: UserSummary; taskCounts: Record<string, number>; totalTasks: number; createdAt: string; updatedAt: string;
}

export interface GithubLink {
  id: UUID; repositoryFullName: string; linkType: 'ISSUE' | 'PULL_REQUEST'; number: number;
  title?: string; url?: string; state?: string;
}

export interface Task {
  id: UUID; projectId: UUID; projectName: string; title: string; description?: string;
  status: TaskStatus; priority: TaskPriority; assignee?: UserSummary; reporter?: UserSummary;
  dueDate?: string; position: number; commentCount: number; githubLinks: GithubLink[];
  createdAt: string; updatedAt: string;
}
export interface Comment { id: UUID; taskId: UUID; author?: UserSummary; body: string; createdAt: string }

export interface KeyValue { key: string; value: string; enabled: boolean }

export interface Collection { id: UUID; name: string; description?: string; requestCount: number; createdAt: string; updatedAt: string }
export interface Folder { id: UUID; parentFolderId?: UUID; name: string; position: number }
export interface SavedRequest {
  id: UUID; collectionId: UUID; folderId?: UUID; name: string; method: HttpMethod; url: string;
  headers: KeyValue[]; queryParams: KeyValue[]; body?: string; bodyType: BodyType; description?: string;
  position: number; createdAt: string; updatedAt: string;
}
export interface CollectionTree { id: UUID; name: string; description?: string; folders: Folder[]; requests: SavedRequest[] }

export interface EnvVariable { key: string; value?: string; enabled: boolean; secret: boolean; hasValue: boolean }
export interface Environment { id: UUID; name: string; variables: EnvVariable[]; updatedAt: string }

export interface ExecutionResult {
  logId: UUID; statusCode?: number; statusText?: string; success: boolean; durationMs: number; sizeBytes: number;
  headers: KeyValue[]; body?: string; bodyIsBinary: boolean; truncated: boolean; contentType?: string;
  errorMessage?: string; finalUrl?: string; unresolvedVariables: string[]; executedAt: string;
}

export interface LogSummary {
  id: UUID; requestId?: UUID; method: string; url: string; host: string; path: string; statusCode?: number;
  success: boolean; errorMessage?: string; durationMs: number; responseSizeBytes: number; createdAt: string;
}
export interface LogDetail extends LogSummary {
  executedBy?: UUID; requestHeaders: KeyValue[]; requestBody?: string; responseHeaders: KeyValue[];
  responseBodyPreview?: string; responseTruncated: boolean;
}
export interface DailyPoint { day: string; total: number; successes: number; failures: number; avgDurationMs: number }
export interface StatusCount { statusCode: number; count: number }
export interface EndpointStat { method: string; host: string; path: string; total: number; failures: number; avgDurationMs: number }
export interface Metrics {
  days: number; total: number; successes: number; failures: number; successRate: number; avgDurationMs: number;
  p95DurationMs: number; daily: DailyPoint[]; statusCodes: StatusCount[]; topEndpoints: EndpointStat[];
}

export interface WebhookEndpoint {
  id: UUID; name: string; description?: string; direction: string; receiveUrl: string; signatureScheme: SignatureScheme;
  enabled: boolean; lastReceivedAt?: string; eventCounts: Record<string, number>; createdAt: string;
}
export interface EndpointWithSecret { endpoint: WebhookEndpoint; secret: string }
export interface WebhookEventSummary {
  id: UUID; endpointId: UUID; endpointName?: string; eventType?: string; status: WebhookEventStatus;
  signatureValid: boolean; attempts: number; duplicateCount: number; lastError?: string; payloadSize: number;
  receivedAt: string; processedAt?: string; nextRetryAt?: string;
}
export interface WebhookEventDetail extends WebhookEventSummary {
  idempotencyKey?: string; headers: KeyValue[]; payload?: string; sourceIp?: string;
}

export interface GithubConfig { oauthConfigured: boolean; demoModeEnabled: boolean; callbackUrl: string }
export interface GithubConnection {
  connected: boolean; type?: 'OAUTH' | 'PERSONAL_TOKEN' | 'DEMO'; githubLogin?: string; status?: 'ACTIVE' | 'ERROR';
  scopes?: string; lastError?: string; demo: boolean; connectedAt?: string;
}
export interface GithubRepo {
  id: UUID; githubRepoId: number; fullName: string; description?: string; privateRepo: boolean; defaultBranch?: string;
  htmlUrl: string; language?: string; stars: number; addedAt: string;
}
export interface AvailableRepo {
  githubRepoId: number; fullName: string; description?: string; privateRepo: boolean; language?: string;
  stars: number; updatedAt?: string; selected: boolean;
}
export interface GhBranch { name: string; sha: string; protectedBranch: boolean }
export interface GhCommit { sha: string; message: string; authorName?: string; authorLogin?: string; date?: string; htmlUrl: string }
export interface GhPull {
  number: number; title: string; state: string; author?: string; draft: boolean; htmlUrl: string;
  headRef?: string; baseRef?: string; createdAt?: string; updatedAt?: string;
}
export interface GhIssue { number: number; title: string; state: string; author?: string; htmlUrl: string; createdAt?: string }

export interface AiStatus { configured: boolean; source: 'WORKSPACE' | 'ENVIRONMENT' | 'NONE'; provider?: AiProvider; model?: string; canConfigure: boolean }
export interface AiConfig { provider: AiProvider; model: string; baseUrl?: string; enabled: boolean; hasApiKey: boolean; updatedAt: string }
export interface ChatMessage { role: 'user' | 'assistant'; content: string }
export interface ChatResponse {
  source: 'AI' | 'FALLBACK'; provider?: string; model?: string; content: string; notice?: string;
  redacted: boolean; inputTokens?: number; outputTokens?: number;
}

export interface Dashboard {
  workspaceId: UUID; workspaceName: string; myRole: WorkspaceRole; members: number; projects: number;
  tasks: { total: number; byStatus: Record<TaskStatus, number>; overdue: number; assignedToMe: number };
  api: {
    collections: number; requests: number; callsLast7Days: number; failedLast7Days: number;
    successRateLast7Days: number; avgDurationMsLast7Days: number; recentCalls: LogSummary[];
  };
  webhooks: { endpoints: number; recentEvents: WebhookEventSummary[] };
  github: { connection: GithubConnection; repositories: number };
  ai: AiStatus;
  recentActivity: Activity[];
}

export const ROLE_ORDER: WorkspaceRole[] = ['VIEWER', 'MEMBER', 'ADMIN', 'OWNER'];
export const atLeast = (role: WorkspaceRole | undefined, min: WorkspaceRole) =>
  role !== undefined && ROLE_ORDER.indexOf(role) >= ROLE_ORDER.indexOf(min);

export const TASK_STATUSES: { value: TaskStatus; label: string }[] = [
  { value: 'BACKLOG', label: 'Backlog' },
  { value: 'TODO', label: 'To Do' },
  { value: 'IN_PROGRESS', label: 'In Progress' },
  { value: 'IN_REVIEW', label: 'In Review' },
  { value: 'DONE', label: 'Done' },
];
export const TASK_PRIORITIES: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'URGENT'];
export const PROJECT_STATUSES: ProjectStatus[] = ['PLANNED', 'ACTIVE', 'ON_HOLD', 'COMPLETED', 'ARCHIVED'];
