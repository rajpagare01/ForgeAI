export interface PatchValidationDetails {
  valid?: boolean;
  target_file?: string;
  applied_hunks?: number;
  changed_lines?: number;
  diff_size_bytes?: number;
  syntax_valid?: boolean;
  finding_resolved?: boolean;
  new_findings_count?: number;
  secrets_detected?: number;
}

export interface PatchValidationResult {
  valid: boolean;
  error?: string;
  details?: PatchValidationDetails;
}

export interface PatchValidationDisplayMetrics {
  astValidLabel: "Yes" | "No";
  astValidClassName: string;
  secretsLabel: string;
  secretsClassName: string;
}

export function derivePatchValidationMetrics(
  result: PatchValidationResult
): PatchValidationDisplayMetrics {
  const details = result.details;
  const astValid =
    typeof details?.syntax_valid === "boolean"
      ? details.syntax_valid
      : Boolean(result.valid && (details?.valid ?? true));

  const astValidLabel = astValid ? "Yes" : "No";
  const astValidClassName = astValid ? "text-emerald-400" : "text-rose-400";

  const rawSecrets = details?.secrets_detected;
  const hasSecretError =
    !result.valid &&
    typeof result.error === "string" &&
    /secret/i.test(result.error);

  let secretsLabel: string;
  let secretsClassName: string;
  if (typeof rawSecrets === "number") {
    secretsLabel = String(rawSecrets);
    secretsClassName = rawSecrets > 0 ? "text-rose-400" : "text-emerald-400";
  } else if (hasSecretError) {
    secretsLabel = "Detected";
    secretsClassName = "text-rose-400";
  } else if (!result.valid) {
    secretsLabel = "N/A";
    secretsClassName = "text-zinc-400";
  } else {
    secretsLabel = "0";
    secretsClassName = "text-emerald-400";
  }

  return {
    astValidLabel,
    astValidClassName,
    secretsLabel,
    secretsClassName,
  };
}
