---
version: alpha
omitted:
  - section: colors
    reason: Native SWT and the active DBeaver theme own colors and contrast.
  - section: typography
    reason: SWT inherits DBeaver and operating system fonts.
  - section: spacing
    reason: SWT GridLayout uses platform layout metrics.
  - section: rounded
    reason: The host operating system owns native control shapes.
  - section: components
    reason: The DBeaver SWT popup and controls are the canonical components.
---

# SQL Ghost Text interface

## Overview

A keyboard-first SQL completion tool inside DBeaver. The host's SWT controls and active theme own the visual identity. Keep the list compact; pair a selected suggestion with a readable details panel so database context is visible without leaving the editor.

## Layout

Place the filter above the results, the details beside the list, and contextual actions under the details. Clamp the popup to the available screen. The result must remain useful during asynchronous metadata loading and when the connection or metadata is unavailable.

## Components

`SuggestionPicker` owns selection and focus behavior, using native `Text`, `List`, and `Button`. Arrow keys select, Enter inserts, Escape closes, and F5 requests examples. Examples never load automatically. A selection change invalidates pending detail and sample responses.

## Do's and Don'ts

- Follow the DBeaver theme instead of hard-coding colors or fonts.
- Identify inferred JOIN conditions as suggestions that need checking.
- Do not persist sampled database values or imply that a small sample describes the whole table.
