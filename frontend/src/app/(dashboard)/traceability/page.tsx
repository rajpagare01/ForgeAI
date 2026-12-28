"use client";

import React, { useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import { useTenant } from "@/lib/tenant-context";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Layers, Plus, ArrowRight } from "lucide-react";
import { Button } from "@/components/ui/button";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorBanner } from "@/components/ui/error-banner";
import { PageSkeleton } from "@/components/ui/skeleton";

export default function TraceabilityRedirectPage() {
  const router = useRouter();
  const { activeWorkspace, isLoading: isTenantLoading } = useTenant();
  const [loading, setLoading] = useState(true);
  const [hasNoProjects, setHasNoProjects] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [retryCount, setRetryCount] = useState(0);

  const retry = useCallback(() => {
    setRetryCount((n) => n + 1);
  }, []);

  useEffect(() => {
    let isMounted = true;
    async function resolveProject() {
      if (isTenantLoading) return;
      if (!activeWorkspace?.id) {
        setLoading(false);
        setHasNoProjects(true);
        setErrorMsg(null);
        return;
      }
      setLoading(true);
      setErrorMsg(null);
      setHasNoProjects(false);
      try {
        const data = await apiClient.get<Array<{ id: string }>>(`/api/v1/projects?workspaceId=${activeWorkspace.id}`);
        if (!isMounted) return;
        if (Array.isArray(data) && data.length > 0) {
          router.replace(`/projects/${data[0].id}/traceability`);
        } else {
          setHasNoProjects(true);
          setLoading(false);
        }
      } catch (err) {
        if (!isMounted) return;
        console.warn("Could not resolve project for traceability spine:", err);
        setErrorMsg(formatUserError(err, "Unable to load projects for traceability."));
        setLoading(false);
      }
    }

    void resolveProject();
    return () => {
      isMounted = false;
    };
  }, [activeWorkspace?.id, isTenantLoading, router, retryCount]);

  if (loading) {
    return <PageSkeleton label="Loading Traceability Spine" />;
  }

  if (errorMsg) {
    return (
      <div className="max-w-2xl mx-auto py-8 space-y-4">
        <ErrorBanner
          title="Unable to resolve Traceability Spine"
          message={errorMsg}
          onRetry={retry}
        />
      </div>
    );
  }

  if (hasNoProjects) {
    return (
      <div className="max-w-2xl mx-auto py-8">
        <EmptyState
          icon={Layers}
          title="No Governed Projects Found"
          description="To inspect the Traceability Spine (Requirements → Tasks → PRs → AI Blast Radius), create a project first."
          secondaryAction={
            <Link href="/projects">
              <Button size="sm" className="h-8 text-xs gap-1.5">
                <Plus className="h-3.5 w-3.5" />
                Go to Projects &amp; Create One
                <ArrowRight className="h-3.5 w-3.5" />
              </Button>
            </Link>
          }
        />
      </div>
    );
  }

  return null;
}
