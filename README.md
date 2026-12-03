# TraceRoot — AI Log Insight and Root Cause Analysis Assistant

**TraceRoot** is an automated backend log analysis and Root Cause Analysis (RCA) service built with **Spring Boot**, **Spring AI (Google Gemini)**, the **ELK Stack (Filebeat, Logstash, Elasticsearch, Kibana)**, **Prometheus**, and **Grafana**.

It continuously monitors application logs and live system metrics to automatically detect root causes, identify affected components, and recommend concrete remediation steps whenever critical incidents (`WARN` / `ERROR`) occur.

---

## System Architecture and Workflow

```mermaid
flowchart LR
    subgraph App["Spring Boot Backend (:9091)"]
        TR["TraceRoot Service"]
        H2[("H2 Checkpoint DB")]
        TR <--> H2
    end

    subgraph Logs["Local Log Storage"]
        LF["traceroot-logger.log"]
    end

    subgraph ELK["ELK Stack"]
        FB["Filebeat"]
        LS["Logstash (:5044)"]
        ES[("Elasticsearch (:9200)")]
        KB["Kibana (:5601)"]
    end

    subgraph Monitoring["Metrics & Visualization"]
        EXP["Node Exporter (:9100)"]
        PROM[("Prometheus (:9090)")]
        GF["Grafana (:3000)"]
    end

    subgraph AI["AI Engine"]
        GM["Google Gemini AI\n(gemini-3.5-flash-lite)"]
    end

    TR -->|Writes JSON logs| LF
    LF -->|Reads local logs| TR
    LF -->|Tails .log files| FB
    FB --> LS
    LS -->|Indexes + severity_score| ES
    ES --> KB
    EXP -->|Host metrics| PROM
    TR -->|Exposes /actuator/prometheus| PROM
    PROM -->|PromQL metrics context| TR
    PROM --> GF
    ES <-->|Queries logs & stores RCA| TR
    TR <-->|Prompts with logs + metrics| GM
    ES --> GF
    GF -->|POST /api/root-analyze/trigger-time-frame| TR
```

1. **Flow 1 — Log Generation**: When `TraceRoot` runs, Logback (`logback-spring.xml`) outputs structured Logstash-JSON logs to `${LOG_FILE_PATH}/traceroot-logger.log` and rotates daily/size-based archives (`traceroot-logger.YYYY-MM-DD.i.log`).
2. **Flow 2 — ELK Ingestion**: **Filebeat** tails the `.log` files and forwards events to **Logstash**, which parses the JSON payload, assigns a `severity_score` (`ERROR = 3`, `WARN = 2`, `INFO = 1`), and indexes documents into **Elasticsearch** (`traceroot-log-rca-assistant-*`) for **Kibana** visualization.
3. **Flow 3 — System & Application Metrics Collection**: **Prometheus** scrapes two layers of telemetry:
   - **Host / Infrastructure metrics** from **Node Exporter** (`node-exporter:9100` — CPU usage, available RAM, network throughput, disk read/write latency).
   - **Application / JVM metrics** from Spring Boot Actuator (`host.docker.internal:9091/actuator/prometheus` — process CPU, JVM heap usage, live threads, HTTP 5xx rate).
   - Both layers are visualized in **Grafana** (auto-provisioned) and queried via PromQL by TraceRoot's `MetricService`.
4. **Flow 4 — Automated and On-Demand AI Root Cause Analysis**:
   - **Scheduled Monitor**: Every 60 seconds, `LogMonitorService` compares new critical logs (`severity_score >= 2`, i.e., `WARN` / `ERROR`) in Elasticsearch against the last checkpoint stored in the local H2 database (`RootAnalyzeLastCheckpoint`). When `>= 5` new critical logs are found, it collects live Prometheus metrics (host + JVM) via `MetricService`, sends the combined prompt to **Google Gemini AI** (`GeminiService` via Spring AI `ChatClient`), and saves the structured `RootAnalyzeOutput` into Elasticsearch (`traceroot-log-rca-result-YYYY-MM-DD`).
   - **On-Demand Time-Frame Trigger**: Grafana (or any REST client) can trigger an analysis for a specific time window via `POST /api/root-analyze/trigger-time-frame` (`RootAnalyzeController`), which fetches historical logs and historical Prometheus metrics for `[from, to]` and writes results to `traceroot-log-rca-time-frame-YYYY-MM-DD`.

---

## Tech Stack & Default Ports

| Component | Technology / Version | Default Port |
| :--- | :--- | :--- |
| **Backend Service** | Java 21, Spring Boot 3.5.9, Spring AI 1.1.2 (Google GenAI) | `9091` |
| **AI Model** | Google Gemini AI (`gemini-3.5-flash-lite`) | HTTPS (Google GenAI API) |
| **Checkpoint DB** | H2 Database (File-based) | Local File (`last-log-checkpoint.mv.db`) |
| **Elasticsearch** | `8.15.0` | `9200` |
| **Logstash** | `8.15.0` | `5044` (Beats) |
| **Kibana** | `8.15.0` | `5601` |
| **Filebeat** | `8.15.0` | Container Agent |
| **Node Exporter** | `prom/node-exporter:latest` | `9100` |
| **Prometheus** | `latest` | `9090` |
| **Grafana** | `latest` | `3000` |

---

## 1. Creating the `.env` File

On startup, `TraceRoot.java` loads environment variables from a `.env` file in the project root using `dotenv-java` and registers them as JVM system properties for `application.properties` and `logback-spring.xml`. Because `.env` is ignored by Git, you need to create it locally.

Create a `.env` file in the `TraceRoot/` directory (next to `pom.xml`):

```dotenv
## Gemini AI API Key
GEMINI_API_KEY=your_gemini_api_key_here

## Change with your H2 file path (stores the last RCA log checkpoint)
DATASOURCE_URL=jdbc:h2:file:/absolute/path/to/TraceRoot/last-log-checkpoint

## Directory path to your .log files (changes based on your OS, no trailing slash)
LOG_FILE_PATH=/absolute/path/to/TraceRoot
```

### Variable Reference
- **`GEMINI_API_KEY`**: API key for authenticating with Google Gemini AI (`gemini-3.5-flash-lite`), mapped to `spring.ai.google.genai.api-key` in `application.properties` (configured with `application/json` response output).
- **`DATASOURCE_URL`**: File-based H2 database URL used by `RootAnalyzeLastCheckpointRepository` to persist the `lastCheckedAt` and `lastRcaTriggeredAt` timestamps across restarts.
- **`LOG_FILE_PATH`**: Absolute directory path (without a trailing `/`) where `traceroot-logger.log` is written by Logback and read by `LogReaderService`.
  - **macOS / Linux example**: `/Users/username/Documents/TraceRoot`
  - **Windows example**: `C:/Users/username/Documents/TraceRoot` *(use forward slashes `/`)*

---

## 2. How to Place the Main Log File as Initial Log to Test

Both `logback-spring.xml` and `LogReaderService` use `LOG_FILE_PATH` from your `.env` to locate log files:

- **Main Active Log File**: `${LOG_FILE_PATH}/traceroot-logger.log`
- **Rolled Historical Log Files**: `${LOG_FILE_PATH}/traceroot-logger.YYYY-MM-DD.i.log` (e.g., `traceroot-logger.2026-10-25.0.log`)

### Option A: Place a Pre-existing `traceroot-logger.log` File
1. Copy or create your initial log file inside the directory pointed to by `LOG_FILE_PATH` and name it **`traceroot-logger.log`**:
   ```text
   <LOG_FILE_PATH>/
   ├── last-log-checkpoint.mv.db          # Auto-generated by H2
   ├── traceroot-logger.log               # <-- Place your main initial log file here
   └── traceroot-logger.2026-10-25.0.log  # <-- (Optional) Rolled date-stamped logs
   ```
2. Ensure each line in `traceroot-logger.log` is a valid single-line JSON log object (as produced by `LogstashEncoder`):
   ```json
   {"@timestamp":"2026-10-27T09:42:55.119619+07:00","@version":"1","message":"Database connection timeout","logger_name":"com.dev.RCA.service.LogMonitorService","thread_name":"scheduling-1","level":"ERROR","level_value":40000,"stack_trace":"java.lang.RuntimeException: Connection refused\n\tat com.dev.RCA.service.DummyLogService.generateDummyLog(DummyLogService.java:15)"}
   ```
3. **Testing Local Log Reading**: When testing via `GET /api/testing/read-local-logs?durationOption=6 hours`, `LogReaderService` filters entries by their `@timestamp` field and only returns `WARN` and `ERROR` logs within the selected window (`5 minutes`, `15 minutes`, `30 minutes`, `1 hour`, `3 hours`, `6 hours`, `12 hours`, `24 hours`, `2 days`, `7 days`, or `30 days` by default).

### Option B: Generate Initial Test Logs via the Built-in API
If you start the application without an existing log file, Logback automatically creates `${LOG_FILE_PATH}/traceroot-logger.log`. You can then inject test `ERROR` or `WARN` logs using `RootTestingController`:

```bash
# Run 5 times to cross the >= 5 critical log (WARN/ERROR) threshold for automatic scheduled RCA
curl "http://localhost:9091/api/testing/generate-dummy-log?level=ERROR&message=Database+connection+timeout"
```

---

## 3. Docker Compose Setup (ELK, Prometheus, Grafana)

All observability configuration files are already included in `TraceRoot/observability/`. Because `docker-compose.yml` mounts your OS-specific host `LOG_FILE_PATH`, it is ignored by Git and should be created in the `TraceRoot/` root directory:

```text
TraceRoot/
├── docker-compose.yml        # Create locally using the template below (gitignored)
└── observability/            # Included in the repository
    ├── elasticsearch.yml
    ├── filebeat.yml
    ├── kibana.yml
    ├── logstash.conf
    ├── prometheus.yml
    └── grafana/
        ├── dashboards/
        │   └── traceroot-overview.json
        └── provisioning/
            ├── dashboards/
            │   └── dashboards.yml
            └── datasources/
                └── datasources.yml
```

### 3.1 `docker-compose.yml`

```yaml
services:
  elasticsearch:
    image: docker.elastic.co/elasticsearch/elasticsearch:8.15.0
    container_name: elasticsearch
    environment:
      - "ES_JAVA_OPTS=-Xms512m -Xmx512m" # Limits RAM usage to 512MB
    volumes:
      - ./observability/elasticsearch.yml:/usr/share/elasticsearch/config/elasticsearch.yml:ro
      - esdata:/usr/share/elasticsearch/data
    ports:
      - "9200:9200"
    networks:
      - elk

  kibana:
    image: docker.elastic.co/kibana/kibana:8.15.0
    container_name: kibana
    volumes:
      - ./observability/kibana.yml:/usr/share/kibana/config/kibana.yml:ro
    ports:
      - "5601:5601"
    depends_on:
      - elasticsearch
    networks:
      - elk

  logstash:
    image: docker.elastic.co/logstash/logstash:8.15.0
    container_name: logstash
    environment:
      - "LS_JAVA_OPTS=-Xms256m -Xmx256m"
    volumes:
      - ./observability/logstash.conf:/usr/share/logstash/pipeline/logstash.conf:ro
    ports:
      - "5044:5044"
    depends_on:
      - elasticsearch
    networks:
      - elk

  filebeat:
    image: docker.elastic.co/beats/filebeat:8.15.0
    container_name: filebeat
    user: root # Required so Filebeat has permission to read mounted log files
    command: ["--strict.perms=false", "-e"]
    volumes:
      - ./observability/filebeat.yml:/usr/share/filebeat/filebeat.yml:ro
      # Replace /absolute/path/to/TraceRoot with your LOG_FILE_PATH from .env
      - /absolute/path/to/TraceRoot:/logs:ro
    depends_on:
      - logstash
    networks:
      - elk

  node-exporter:
    image: prom/node-exporter:latest
    container_name: node-exporter
    ports:
      - "9100:9100"
    restart: unless-stopped
    networks:
      - elk

  prometheus:
    image: prom/prometheus:latest
    container_name: prometheus
    ports:
      - "9090:9090"
    volumes:
      - ./observability/prometheus.yml:/etc/prometheus/prometheus.yml:ro
      - prometheus_data:/prometheus
    command:
      - '--config.file=/etc/prometheus/prometheus.yml'
    extra_hosts:
      - "host.docker.internal:host-gateway"
    depends_on:
      - node-exporter
    restart: unless-stopped
    networks:
      - elk

  grafana:
    image: grafana/grafana:latest
    container_name: grafana
    ports:
      - "3000:3000"
    environment:
      - GF_SECURITY_ADMIN_USER=admin
      - GF_SECURITY_ADMIN_PASSWORD=admin
    volumes:
      - grafana_data:/var/lib/grafana
      - ./observability/grafana/provisioning/datasources:/etc/grafana/provisioning/datasources:ro
      - ./observability/grafana/provisioning/dashboards:/etc/grafana/provisioning/dashboards:ro
      - ./observability/grafana/dashboards:/var/lib/grafana/dashboards:ro
    depends_on:
      - prometheus
      - elasticsearch
    restart: unless-stopped
    networks:
      - elk

volumes:
  esdata:
  prometheus_data:
  grafana_data:

networks:
  elk:
    driver: bridge
```

### 3.2 `observability/filebeat.yml`

Mounts your host `LOG_FILE_PATH` (mapped to `/logs` in the container) and ships `traceroot-logger.log` events to Logstash:

```yaml
filebeat.inputs:
  - type: filestream
    id: my-filestream-id
    enabled: true
    paths:
      - /logs/traceroot-logger.log

output.logstash:
  hosts: ["logstash:5044"]
```

### 3.3 `observability/logstash.conf`

`LogQueryService` searches the `traceroot-log-rca-assistant-*` index and filters by `severity_score` (`1` = `INFO`, `2` = `WARN`, `3` = `ERROR`). This Logstash pipeline parses the JSON log line, computes `severity_score`, and strips unused Beats metadata fields:

```ruby
input {
  beats {
    port => 5044
  }
}

filter {
  json {
    source => "message"
    skip_on_invalid_json => true
  }

  if [level] == "ERROR" {
    mutate { add_field => { "severity_score" => 3 } }
  } else if [level] == "WARN" {
    mutate { add_field => { "severity_score" => 2 } }
  } else {
    mutate { add_field => { "severity_score" => 1 } }
  }

  mutate {
    convert => { "severity_score" => "integer" }
  }

  mutate {
    remove_field => [
      "host",
      "ecs",
      "input",
      "log",
      "@version",
      "event",
      "tags",
      "agent",
      "sort"
    ]
  }
}

output {
  stdout {
    codec => rubydebug
  }

  elasticsearch {
    hosts => ["http://elasticsearch:9200"]
    index => "traceroot-log-rca-assistant-%{+YYYY.MM.dd}"
  }
}
```

### 3.4 `observability/elasticsearch.yml`

Configures Elasticsearch as a single-node search and storage engine with security disabled for local development:

```yaml
cluster.name: "docker-cluster"
network.host: 0.0.0.0
discovery.type: single-node
xpack.security.enabled: false
```

### 3.5 `observability/kibana.yml`

Configures Kibana to connect to Elasticsearch and expose the log visualization UI:

```yaml
server.name: kibana
server.host: "0.0.0.0"
elasticsearch.hosts: ["http://elasticsearch:9200"]
```

### 3.6 `observability/prometheus.yml`

Prometheus scrapes **Node Exporter** (host CPU, memory, network, disk latency) and **Spring Boot Actuator** (`/actuator/prometheus` for JVM heap, process CPU, threads, and HTTP 5xx rates), plus self-health monitoring:

```yaml
global:
  scrape_interval: 15s
  evaluation_interval: 15s

scrape_configs:
  - job_name: 'prometheus'
    static_configs:
      - targets: ['localhost:9090']

  - job_name: 'node-exporter'
    static_configs:
      - targets: ['node-exporter:9100']

  - job_name: 'spring-boot'
    metrics_path: '/actuator/prometheus'
    static_configs:
      - targets: ['host.docker.internal:9091']
```

### 3.7 Starting the Docker Stack

From the `TraceRoot` project directory:

```bash
cd TraceRoot
docker compose up -d
```

Once running, access the services at:
- **Elasticsearch**: `http://localhost:9200`
- **Kibana**: `http://localhost:5601`
- **Node Exporter**: `http://localhost:9100/metrics`
- **Prometheus**: `http://localhost:9090` (check **Status -> Targets** to confirm `node-exporter` and `spring-boot` are `UP`)
- **Grafana**: `http://localhost:3000` (Default credentials: `admin` / `admin`)
  - Datasources and the **TraceRoot — System, JVM & RCA Overview** dashboard are auto-provisioned from `observability/grafana/`:
    - **Prometheus** (`http://prometheus:9090`)
    - **Elasticsearch - App Logs** (`traceroot-log-rca-assistant-*`)
    - **Elasticsearch - Scheduled RCA** (`traceroot-log-rca-result-*`)
    - **Elasticsearch - Time-Frame RCA** (`traceroot-log-rca-time-frame-*`)

---

## 4. Running the Spring Boot Application

From the `TraceRoot` project directory:

```bash
cd TraceRoot
./mvnw spring-boot:run
```

The backend server will start on **`http://localhost:9091`** (with CORS enabled for Grafana at `http://localhost:3000` and Prometheus metrics exposed at `http://localhost:9091/actuator/prometheus`).

---

## 5. API Endpoints Reference

### Root Analyze Controller (`/api/root-analyze`)
| Method | Endpoint | Query Params | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/root-analyze/trigger-time-frame` | `from` (epoch ms), `to` (epoch ms) | Fetches critical logs (`severity_score >= 2`) between `from` and `to`, queries Prometheus metrics, runs Gemini AI RCA, and indexes the result into `traceroot-log-rca-time-frame-YYYY-MM-DD`. |

### Testing Controller (`/api/testing`)
| Method | Endpoint | Query Params | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/testing/generate-dummy-log` | `level` (`INFO`/`WARN`/`ERROR`), `message` | Writes a test log entry (with stack trace on `ERROR`) to `traceroot-logger.log`. |
| `GET` | `/api/testing/read-local-logs` | `durationOption` (default: `6 hours`) | Reads `WARN`/`ERROR` logs directly from local `traceroot-logger*.log` files in `LOG_FILE_PATH`. |
| `GET` | `/api/testing/generate-rca-with-local-logs` | `durationOption` (default: `6 hours`) | Generates Gemini AI RCA directly from local `.log` files + live Prometheus metrics. |
| `GET` | `/api/testing/all-critical-log` | *(none)* | Returns all logs with `severity_score >= 1` from Elasticsearch (`traceroot-log-rca-assistant-*`). |
| `GET` | `/api/testing/get-root-analyze-output` | *(none)* | Retrieves all stored AI RCA results from `traceroot-log-rca-result-*`. |
| `GET` | `/api/testing/generate-root-analyze-output` | *(none)* | Generates Gemini AI RCA from Elasticsearch critical logs (`severity_score >= 2`) + live Prometheus metrics. |
| `GET` | `/api/testing/generate-root-analyze-with-info` | *(none)* | Generates Gemini AI RCA including `INFO` logs (`severity_score >= 1`) + live Prometheus metrics. |
| `GET` | `/api/testing/generate-root-analyze-with-max-metrics` | *(none)* | Simulates high resource stress (`99%` CPU, `0.2 GB` free RAM, `100ms` disk latency) and generates Gemini AI RCA. |
| `GET` | `/api/testing/count-critical-log` | `lastTriggered` (ISO-8601), `minScore` | Counts critical logs in Elasticsearch since `lastTriggered`. |
| `GET` | `/api/testing/get-new-log` | `lastTriggered` (ISO-8601), `minScore` | Fetches critical logs in Elasticsearch since `lastTriggered`. |
| `GET` | `/api/testing/get-metrics` | `from` (optional epoch ms), `to` (optional epoch ms) | Returns host (`node-exporter`) + JVM (`spring-boot`) metrics parsed from Prometheus (`SystemMetric`), live or for `[from, to]`. |
| `GET` | `/api/testing/instant-metrics` | `promQl` | Executes a raw PromQL instant query against Prometheus. |
| `GET` | `/api/testing/generate-h2` | *(none)* | Returns the checkpoint rows stored in the local H2 database. |
