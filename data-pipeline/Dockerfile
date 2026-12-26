# syntax=docker/dockerfile:1
# Reproducible Geospatial Data Pipeline for Nepal Tip-to-Toe
# Builds:
#   1. Vector Base Tiles (.pmtiles) via Planetiler from Geofabrik nepal-latest.osm.pbf
#   2. DEM Terrarium Raster Tiles (.mbtiles) + 10m/20m/50m Contours (.pmtiles) via GDAL + Tippecanoe
#   3. 10-Layer Master Spatial DB (nepal_master.db with FTS5 + R-Tree) + Vector Overlay (.pmtiles)
#   4. Elevation-Aware Offline Routing Graph (GraphHopper: trek_foot, offroad_4x4, highway_vehicle)
#   5. Regional Pack Splits + SHA-256 manifest.json

FROM ghcr.io/osgeo/gdal:ubuntu-small-3.10.2

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64

RUN apt-get update && apt-get install -y --no-install-recommends \
    bash \
    build-essential \
    ca-certificates \
    curl \
    git \
    jq \
    libsqlite3-dev \
    openjdk-21-jre-headless \
    python3 \
    python3-pip \
    python3-venv \
    sqlite3 \
    unzip \
    zlib1g-dev \
    && rm -rf /var/lib/apt/lists/*

# Build Tippecanoe from Felt official source (pinned tag)
RUN git clone --depth 1 --branch 2.71.0 https://github.com/felt/tippecanoe.git /tmp/tippecanoe \
    && make -C /tmp/tippecanoe -j"$(nproc)" \
    && make -C /tmp/tippecanoe install \
    && rm -rf /tmp/tippecanoe

# Install go-pmtiles CLI (pinned version)
ARG PMTILES_VERSION=1.24.0
ARG TARGETARCH=amd64
RUN ARCH_TAG=$([ "$TARGETARCH" = "arm64" ] && echo "arm64" || echo "x86_64") \
    && curl -fsSL "https://github.com/protomaps/go-pmtiles/releases/download/v${PMTILES_VERSION}/go-pmtiles_${PMTILES_VERSION}_Linux_${ARCH_TAG}.tar.gz" \
       -o /tmp/pmtiles.tar.gz \
    && tar -xzf /tmp/pmtiles.tar.gz -C /usr/local/bin pmtiles \
    && chmod +x /usr/local/bin/pmtiles \
    && rm -f /tmp/pmtiles.tar.gz

# Install Planetiler JAR (pinned version)
ARG PLANETILER_VERSION=0.8.3
RUN mkdir -p /opt/planetiler \
    && curl -fsSL "https://github.com/onthegomap/planetiler/releases/download/v${PLANETILER_VERSION}/planetiler.jar" \
       -o /opt/planetiler/planetiler.jar

# Install GraphHopper Web Uber-JAR (pinned version)
ARG GRAPHHOPPER_VERSION=11.0
RUN mkdir -p /opt/graphhopper \
    && curl -fsSL "https://repo1.maven.org/maven2/com/graphhopper/graphhopper-web/${GRAPHHOPPER_VERSION}/graphhopper-web-${GRAPHHOPPER_VERSION}.jar" \
       -o /opt/graphhopper/graphhopper-web.jar

WORKDIR /pipeline
COPY requirements.txt /pipeline/requirements.txt
RUN python3 -m venv /opt/venv \
    && /opt/venv/bin/pip install --no-cache-dir --upgrade pip \
    && /opt/venv/bin/pip install --no-cache-dir -r /pipeline/requirements.txt

ENV PATH="/opt/venv/bin:${PATH}"

COPY . /pipeline
RUN chmod +x /pipeline/*.sh

ENTRYPOINT ["/bin/bash"]
