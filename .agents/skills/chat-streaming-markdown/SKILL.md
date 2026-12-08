---
name: "chat-streaming-markdown"
description: >-
  Frontend engineering skill for real-time markdown parsing, syntax-highlighted code block
  rendering, copy-to-clipboard interactions, and smooth token delta streaming without layout shift.
---

# Chat Streaming & Markdown Rendering

This skill details how to parse and render formatted markdown and code blocks in real-time AI assistant chat interfaces.

## 1. Fast Streaming Parser Architecture
When an AI agent streams tokens via Server-Sent Events (SSE), re-parsing the entire message AST on every 30ms token chunk causes severe UI frame drops. Follow this chunking pipeline:

1. **Streaming Buffer**:
   - Accumulate incoming deltas into a thread-safe string buffer.
   - Flush updates to UI state at throttled 50ms intervals.

2. **Block-Level Segmentation**:
   - Split raw message text into discrete blocks:
     - `PlainMarkdownBlock`: Regular paragraphs, headers, bullet lists.
     - `FencedCodeBlock`: Text enclosed within triple backticks (```` ```language ... ``` ````).
     - `ThinkingBlock`: Chain-of-thought enclosed within `<think> ... </think>`.
   - Preserve unclosed trailing code blocks during streaming so code renders progressively without waiting for the closing backticks.

## 2. Code Block Component Requirements
Every fenced code block rendered in the assistant chat bubble must feature:
1. **Header Bar**:
   - Language label pill (e.g., `kotlin`, `typescript`, `python`, `bash`, `json`).
   - One-tap "Copy" button with transient `Copied!` tooltip or checkmark feedback.
2. **Syntax Highlighting**:
   - Keyword, string, number, comment, and type coloring tuned to the active theme palette.
   - Dark/Light contrast compliance with zero unreadable text.
3. **Monospaced Typography**:
   - `JetBrains Mono` or system monospace font at 12sp.
   - Horizontal scroll support with soft edge fade indicators.
4. **Code Container Styling**:
   - Rounded corners (`8.dp` or `12.dp`).
   - Distinct surface color (`surfaceSubtle` or dark charcoal).
   - Crisp 1dp border separating code from conversational message body.

## 3. Inline Elements
- **Inline Code**: Render backtick-wrapped text (`` `val x = 1` ``) inside a pill-shaped badge with subtle border and monospace styling.
- **Bold / Emphasis**: Bold text (`**text**`) with 650/700 font weight; italics (`*text*`) with cursive slant.
- **Lists & Bullets**: Indented bullet rows with clean bullet point symbols (`•` or `-`).
