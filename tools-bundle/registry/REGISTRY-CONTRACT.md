# Tool Registry Contract

## Purpose
The registry is the single metadata source for tools shipped in this repository. An entry describes a tool; it does not grant permissions or make a tool trusted automatically.

## Required metadata
Every tool entry must provide:
- id: globally unique, stable reverse-domain style identifier.
- name, description, version, category.
- entrypoint: repository-relative path under tools/.
- execution.interface: explicitly supported execution contract.
- requirements: dependency checks, not installation instructions.
- permissions: least-privilege declaration.
- status.integration and status.test_status: honest lifecycle state.

## Lifecycle states
- standalone: available as a repository tool, not connected to the Android app.
- adapter-ready: has a reviewed app adapter contract, but app wiring is not verified.
- integrated: invoked through the app Tool Manager and covered by integration tests.
- unavailable: dependency or platform requirement is not met.
- failed: latest readiness or execution check failed.

A tool must never be labelled integrated solely because its script exists.

## Discovery and validation
The Android-side registry loader should parse this manifest, reject duplicate IDs, validate entrypoint containment under the tools root, and reject unknown execution interfaces. Discovery must be deterministic and must not execute a tool.

A future dynamic discovery step may scan tool manifests under category directories, but must merge them through this contract and reject duplicate IDs. It must not execute arbitrary files found during scanning.

## Permission model
Metadata is descriptive, not an authorization grant. The Tool Manager must enforce app-owned policy and ask for explicit user confirmation before sensitive or destructive operations. No tool receives root/elevated privileges implicitly.

## Compatibility
Registry schema changes require a schema version increment when backwards-incompatible. Tool versions follow semantic versioning where practical. Missing optional metadata must not crash the app; invalid required metadata makes that entry unavailable and emits a diagnostic event.
