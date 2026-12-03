# Decisions

- Reuse DBeaver and JFace/SWT components; do not introduce a full SQL parser or external inference.
- Unknown cropped PostgreSQL dollar-string state abstains until background partitioning resolves it.
- Native automatic completion suppresses the plugin's second automatic list. The key policy passes Tab to an active native session and clears the ghost preview; installed DBeaver verification remains open.
- The owner permits skipping intermediate DBeaver installation and P2 packaging. Final RC gates are unchanged.
- FAST uses a verified current production build and selected tests; STANDARD also runs the SWT/JFace fixture. Rebuild production after changes before reusing `QA_JAR` or `QA_CLASSES`.
