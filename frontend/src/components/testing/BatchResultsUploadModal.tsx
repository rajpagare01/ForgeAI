"use client";

import React, { useState } from "react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { BatchTestResultsResponse } from "@/types";
import { AlertCircle, Upload } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";

interface BatchResultsUploadModalProps {
  open: boolean;
  runId: string;
  onClose: () => void;
  onIngested: (resp: BatchTestResultsResponse) => Promise<void> | void;
}

const SAMPLE_JSON = JSON.stringify(
  {
    results: [
      {
        suiteName: "CheckoutApiSuite",
        testName: "shouldEnforceTenantIsolationOnRefund",
        classname: "com.forgeai.checkout.RefundSecurityTest",
        requirementKey: "REQ-CHECKOUT-12",
        status: "PASSED",
        durationMs: 142,
      },
    ],
  },
  null,
  2
);

export function BatchResultsUploadModal({
  open,
  runId,
  onClose,
  onIngested,
}: BatchResultsUploadModalProps) {
  const [payloadText, setPayloadText] = useState(SAMPLE_JSON);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    let parsed: unknown;
    try {
      parsed = JSON.parse(payloadText);
    } catch {
      setError("Invalid JSON syntax.");
      return;
    }

    const items = Array.isArray(parsed)
      ? parsed
      : parsed && typeof parsed === "object" && Array.isArray((parsed as { results?: unknown[] }).results)
        ? (parsed as { results: unknown[] }).results
        : null;

    if (!items || items.length === 0) {
      setError('Provide either { "results": [...] } or a non-empty JSON array of test result objects.');
      return;
    }

    setIsSubmitting(true);
    try {
      const resp = await apiClient.ingestTestResultsBatch<BatchTestResultsResponse>(runId, {
        results: items,
      });
      await onIngested(resp);
      onClose();
    } catch (err) {
      setError(formatUserError(err, "Failed to ingest batch test results."));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Dialog open={open} onOpenChange={(next) => !next && onClose()}>
      <DialogHeader>
        <div className="flex items-center justify-between w-full">
          <div className="flex items-center gap-2">
            <Upload className="h-4 w-4 text-zinc-300" />
            <DialogTitle>Batch Ingest Test Results (JSON)</DialogTitle>
          </div>
          <DialogClose onClose={onClose} />
        </div>
        <DialogDescription>
          Submit structured test result items directly into run <code className="font-mono text-zinc-200">{runId.slice(0, 8)}</code> via <code className="font-mono text-zinc-200">POST /results/batch</code>.
        </DialogDescription>
      </DialogHeader>

      {error && (
        <div className="my-2 flex items-center gap-2 rounded border border-rose-900/60 bg-rose-950/20 p-2.5 text-xs text-rose-300">
          <AlertCircle className="h-4 w-4 shrink-0 text-rose-400" />
          <span>{error}</span>
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-3 my-3">
        <textarea
          value={payloadText}
          onChange={(e) => setPayloadText(e.target.value)}
          rows={11}
          aria-label="Batch Test Results JSON Payload"
          className="w-full rounded-md border border-[#26262C] bg-[#09090B] p-3 text-xs font-mono text-zinc-200 focus:outline-none focus:border-zinc-400"
          required
        />
        <DialogFooter>
          <Button type="button" variant="outline" size="sm" onClick={onClose} className="h-8 text-xs border-[#26262C]">
            Cancel
          </Button>
          <Button
            type="submit"
            size="sm"
            disabled={isSubmitting}
            className="h-8 text-xs bg-zinc-100 hover:bg-zinc-200 text-zinc-900 font-medium"
          >
            {isSubmitting ? "Ingesting..." : "Ingest Results"}
          </Button>
        </DialogFooter>
      </form>
    </Dialog>
  );
}
