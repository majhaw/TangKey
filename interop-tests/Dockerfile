# SPDX-License-Identifier: GPL-3.0-only
ARG BASE
FROM ${BASE}
RUN apt-get update && apt-get install -y --no-install-recommends clevis clevis-luks cryptsetup-bin jose curl ca-certificates \
    && rm -rf /var/lib/apt/lists/*
COPY clevis-roundtrip.sh /usr/local/bin/clevis-roundtrip
ENTRYPOINT ["/bin/bash", "/usr/local/bin/clevis-roundtrip"]
