import { NextRequest, NextResponse } from "next/server";
import {
  attachRefreshCookie,
  buildForwardedHeaders,
  resolveGatewayUrl,
  stripRefreshToken,
} from "@/lib/bff-auth";

export async function POST(req: NextRequest) {
  try {
    const body = await req.json().catch(() => ({}));
    const action = typeof body?.action === "string" ? body.action : "login";

    let targetPath = "/api/v1/auth/login";
    let upstreamBody: Record<string, unknown> = body;
    if (action === "mfa") {
      targetPath = "/api/v1/auth/mfa/challenge";
      upstreamBody = {
        mfaChallengeToken: body?.mfaChallengeToken,
        code: body?.code,
      };
    } else if (action === "github") {
      targetPath = "/api/v1/auth/github/callback";
      upstreamBody = {
        code: body?.code,
        state: body?.state,
        redirectUri: body?.redirectUri,
      };
    } else {
      upstreamBody = {
        email: body?.email,
        password: body?.password,
      };
    }

    const upstream = await fetch(`${resolveGatewayUrl()}${targetPath}`, {
      method: "POST",
      headers: buildForwardedHeaders(req),
      body: JSON.stringify(upstreamBody),
      cache: "no-store",
    });

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      return NextResponse.json(data, { status: upstream.status });
    }

    const safePayload = {
      ...stripRefreshToken(data),
      sessionCookieSet: Boolean(data?.refreshToken),
    };
    const res = NextResponse.json(safePayload, { status: upstream.status });
    if (typeof data?.refreshToken === "string" && data.refreshToken.length > 0) {
      attachRefreshCookie(res, data.refreshToken);
    }
    return res;
  } catch (err: any) {
    return NextResponse.json(
      { error: "Auth BFF login failed", message: err?.message || "Gateway unreachable" },
      { status: 502 }
    );
  }
}
