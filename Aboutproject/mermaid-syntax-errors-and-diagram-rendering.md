# Mermaid `Syntax error in text (mermaid version 10.9.8)` — Root Causes & Interview Guide

## 1. Executive Summary

The message **`Syntax error in text — mermaid version 10.9.8`** appears when the **Mermaid v10.9.8** parser rejects a diagram block because the diagram text violates Mermaid's lexer/grammar rules.

In ForgeAI, this exact version (`10.9.8`) comes from two places:
1. **Frontend Runtime Renderer ([MarkdownMermaidViewer.tsx](file:///c:/Users/asus/OneDrive/Desktop/Desktop%201/7th%20sem/major/ForgeAI/frontend/src/components/ai/MarkdownMermaidViewer.tsx#L100-L131)):** Loads `https://cdn.jsdelivr.net/npm/mermaid@10/dist/mermaid.esm.min.mjs` dynamically from jsDelivr (which resolves `mermaid@10` to **`10.9.8`**) and calls `await mermaid.render(...)` directly without pre-validating via `await mermaid.parse(code, { suppressErrors: true })`. When `mermaid.render(...)` fails on invalid syntax in Mermaid 10.9.8 without a custom `container` argument, Mermaid injects its bomb/error `<svg>` (`Syntax error in text / mermaid version 10.9.8`) directly into `document.body` while throwing to the `catch` block.
2. **Markdown Previewers (VS Code / IDE / Web Preview):** IDE Markdown previews that bundle Mermaid `10.9.8` also render that error graphic whenever a ` ```mermaid ` fenced block in documentation contains unescaped syntax errors.

---

## 2. Specific Causes Found in ForgeAI

### A. Unquoted Special Characters Inside Node Labels (`[...]`) — Observed in Live `ai_db` & Docs
In Mermaid v10, parentheses `( )`, curly braces `{ }`, nested brackets `[ ]`, or extra delimiters inside unquoted `[...]` are tokenized as node shape syntax (such as stadium `([...])` or cylinder `[(...)]`) rather than plain text.

1. **Observed in stored `SYSTEM_DESIGN` document (`generated_documents` ID `525450af-4ac7-4a25-9368-7d1541eac0cb`):**
   ```text
   REPO -->|Domain Events| EVENT[Event Bus (Kafka/Redis)]
   ```
   Unquoted `(Kafka/Redis)` inside `[...]` breaks Mermaid v10.9.8 parsing. Quoting the label (`EVENT["Event Bus (Kafka/Redis)"]`) fixes it.

2. **Observed in [github-authentication-and-resilience.md](file:///c:/Users/asus/OneDrive/Desktop/Desktop%201/7th%20sem/major/ForgeAI/Aboutproject/github-authentication-and-resilience.md#L152-L221):**
   - Line 152: `BackoffCheck -- Yes --> Sleep[Sleep Math.min(Retry-After, 5s)] --> CallAPI`
   - Line 221: `RMQ --> DLQ[Dead Letter Queue (After 5 Attempts)]`
   Both have unquoted parentheses inside `[...]`.

### B. Unescaped Identifiers & Missing Prompt Guardrails in `ai-service`
1. **Prompt lacks quoting rules ([document_generation_service.py](file:///c:/Users/asus/OneDrive/Desktop/Desktop%201/7th%20sem/major/ForgeAI/services/ai-service/app/application/document_generation_service.py#L259)):**
   The LLM prompt only instructs: `Include a Mermaid system architecture diagram (graph TD).` Without explicit instructions to quote node labels (`ID["Label (Detail)"]`) or a server-side sanitizer/validator, LLMs frequently emit unquoted parentheses, slashes, or Markdown backticks inside diagram blocks.
2. **Incomplete identifier sanitization in deterministic collectors:**
   - [dependency_collector.py](file:///c:/Users/asus/OneDrive/Desktop/Desktop%201/7th%20sem/major/ForgeAI/services/ai-service/app/application/doc_collectors/dependency_collector.py#L113-L115): Replaces `-` and `.` with `_`, but leaves `/`, spaces, `@`, `:`, or parentheses if present in module identifiers (`services/ai-service`).
   - [data_model_collector.py](file:///c:/Users/asus/OneDrive/Desktop/Desktop%201/7th%20sem/major/ForgeAI/services/ai-service/app/application/doc_collectors/data_model_collector.py#L117-L131): Sanitizes `safe_tname` when emitting `erDiagram` entity blocks, but emits raw `src` and `tgt` on line 131 relationship edges instead of sanitized entity names.

### C. Why the Default Mermaid Error Box Still Appears in `MarkdownMermaidViewer.tsx`
```mermaid
flowchart TD
    MD["Markdown Content with mermaid Fence"] --> Render["mermaid.render(id, code) without container"]
    Render -- "Valid Syntax" --> SVG["Return SVG -> Sanitize -> Display Card"]
    Render -- "Invalid Syntax" --> Leak["Mermaid 10.9.8 Appends Error SVG to document.body"]
    Leak --> CatchBlock["React catch renders fallback notice in card"]
    PreCheck["Fix: mermaid.parse(code, { suppressErrors: true }) First"] -.-> Render
```

---

## 3. Recommended Fixes (Summary)
1. **Pre-validate in `MarkdownMermaidViewer.tsx`:** Call `const isValid = await mermaid.parse(m.code, { suppressErrors: true })` before calling `mermaid.render(...)`, or supply a temporary sandboxed container node so Mermaid 10.9.8 never leaks its bomb SVG onto `document.body`.
2. **Always double-quote node labels in Mermaid diagrams:** Write `NodeId["Label (With Details)"]` instead of `NodeId[Label (With Details)]`, and sanitize all graph node IDs with `re.sub(r"[^A-Za-z0-9_]", "_", id)` in both `dependency_collector.py` and `data_model_collector.py`.
3. **Add diagram syntax constraints to the LLM prompt:** Instruct `document_generation_service.py` to quote all node labels (`ID["..."]`) and use valid alphanumeric node IDs (`A-Z`, `a-z`, `0-9`, `_`).

---

## 4. Interview Q&A: Handling Diagram Rendering & LLM Output Reliability

### Question
> *"When rendering LLM-generated Mermaid diagrams or documentation charts in a web app, why do users hit `Syntax error in text` in Mermaid 10.9.8, and how do you prevent broken diagrams from leaking error SVGs or crashing the UI?"*

### 30-Second Elevator Pitch
> *"In Mermaid v10 (`10.9.8`), syntax errors most often happen because LLMs or string templates emit unquoted special characters—like parentheses `(Kafka/Redis)`, slashes, or colons—inside square-bracket node labels `A[...]`, which Mermaid's lexer parses as node-shape tokens. Worse, calling `mermaid.render()` directly without a container element causes Mermaid 10 to append its default bomb error SVG onto `document.body` before throwing. We prevent this in two layers: defensively validating/sanitizing diagram identifiers and quoting rules at generation time, and pre-checking syntax in the UI with `mermaid.parse(code, { suppressErrors: true })` (plus DOM sanitization) so invalid diagrams fall back cleanly to raw code."*

### 2-Minute STAR Answer
- **Situation:** In ForgeAI's automated system design documents (`generated_documents`) and markdown architecture docs, diagrams are rendered dynamically using `mermaid@10` (`10.9.8`). Several diagrams contained node labels like `EVENT[Event Bus (Kafka/Redis)]` or `DLQ[Dead Letter Queue (After 5 Attempts)]`.
- **Task:** Diagnose why Mermaid 10.9.8 showed `"Syntax error in text"`, isolate both generator bugs and UI error-rendering leaks, and make diagram rendering fail gracefully.
- **Action:**
  1. Audited stored `generated_documents` in PostgreSQL (`ai_db`), backend collectors (`dependency_collector.py`, `data_model_collector.py`, `document_generation_service.py`), and `MarkdownMermaidViewer.tsx`.
  2. Identified that Mermaid v10 treats unquoted `(` inside `[...]` as a sub-shape delimiter, while `mermaid.render(id, code)` without prior `mermaid.parse(..., { suppressErrors: true })` or a scoped container leaks an error `<svg>` into `document.body`.
  3. Recommended quoting all complex node labels (`["..."]`), normalizing all node/table IDs to `[A-Za-z0-9_]` consistently on both node definitions and edges, and pre-validating with `mermaid.parse(..., { suppressErrors: true })` before calling `render()`.
- **Result:** Users see clean rendered diagrams instead of cryptic bomb SVGs, and any malformed LLM diagram degrades cleanly to inspectable raw source with zero XSS risk thanks to SVG sanitization.
