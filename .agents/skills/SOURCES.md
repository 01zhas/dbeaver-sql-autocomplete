# Vendored agent skills

These files are upstream skill instructions; their licenses apply to the vendored files, not to the project as a whole.

- Ponytail: https://github.com/DietrichGebert/ponytail, commit `ebd8654c2c627f721eb8f9c0d1bd4090a29f9e10`; MIT license in `ponytail/LICENSE`.
- Caveman: https://github.com/JuliusBrussee/caveman, commit `41d4d9afb04a62a4ced3285326998b44895493b1`; Apache-2.0 license and notice in `caveman/`.
- Karpathy Guidelines: https://github.com/multica-ai/andrej-karpathy-skills, commit `2c606141936f1eeef17fa3043a72095b4765b9c2`; upstream skill front matter declares MIT.

- Superpowers: https://github.com/obra/superpowers (MIT), not vendored; install in Claude Code with `/plugin install superpowers@claude-plugins-official`. Skills named in `dbeaver-plugin-dev` (brainstorming, writing-plans, test-driven-development, systematic-debugging, verification-before-completion, requesting-code-review) are taken from its published list; read their text after installing.
- `dbeaver-plugin-dev`: project-authored ecosystem skill (seven modes), derived from the six dbeaver-* repositories.

RTK is installed separately; see https://github.com/rtk-ai/rtk. Project hook setup requires a Codex CLI restart and project-hook trust.

## RTK bootstrap for Linux x86-64

Install the same verified RTK release in each environment; the project does not vendor the binary. Use the official installation guide for other platforms. Project hook activation requires restarting Codex CLI and trusting the project hook when prompted.

```sh
rtk_temp_dir="$(mktemp -d)" &&
curl -fsSL https://github.com/rtk-ai/rtk/releases/download/v1.3.0/rtk-x86_64-unknown-linux-musl.tar.gz -o "$rtk_temp_dir/rtk.tar.gz" &&
printf '%s  %s\n' cdef84131115926a1a9c42aa4ec24cdadfac430d757f90424d3c07876aa83163 "$rtk_temp_dir/rtk.tar.gz" | sha256sum -c - &&
mkdir -p "$HOME/.local/bin" &&
tar -xzf "$rtk_temp_dir/rtk.tar.gz" -C "$HOME/.local/bin" rtk &&
"$HOME/.local/bin/rtk" --version
```

If `~/.local/bin` is not on `PATH`, add it through the normal shell configuration. The automatic hook applies only when the host supports Codex CLI `PreToolUse` hooks; use explicit `rtk` commands otherwise.
