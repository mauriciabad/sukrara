# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The relay as one container (README.md "Your own relay"). It may read its settings and use the network, nothing else:
# no file is written.
FROM denoland/deno:2.9.8
WORKDIR /relay
COPY hpke.ts relay.ts server.ts ./
RUN deno check server.ts
USER deno
EXPOSE 8080
CMD ["deno", "run", "--no-prompt", "--allow-env", "--allow-net", "server.ts"]
