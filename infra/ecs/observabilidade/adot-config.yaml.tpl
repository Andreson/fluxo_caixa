extensions:
  health_check:
    endpoint: 0.0.0.0:13133

  ecs_observer:
    refresh_interval: 30s
    cluster_name: '${cluster}'
    cluster_region: '${regiao}'
    result_file: '/tmp/ecs_sd_targets.yaml'
    services:
      - name_pattern: '^core-api$'
        task_definitions:
          - job_name: 'core-api'
            metrics_path: '/actuator/prometheus'
            metrics_ports:
              - 9081
            arn_pattern: '.*:task-definition/${prefixo}-core-api:[0-9]+$'
      - name_pattern: '^producer-outbox-relay$'
        task_definitions:
          - job_name: 'producer-outbox-relay'
            metrics_path: '/actuator/prometheus'
            metrics_ports:
              - 9082
            arn_pattern: '.*:task-definition/${prefixo}-producer-outbox-relay:[0-9]+$'
      - name_pattern: '^consumer-consolidation-data$'
        task_definitions:
          - job_name: 'consumer-consolidation-data'
            metrics_path: '/actuator/prometheus'
            metrics_ports:
              - 9083
            arn_pattern: '.*:task-definition/${prefixo}-consumer-consolidation-data:[0-9]+$'
      - name_pattern: '^reports-api$'
        task_definitions:
          - job_name: 'reports-api'
            metrics_path: '/actuator/prometheus'
            metrics_ports:
              - 9084
            arn_pattern: '.*:task-definition/${prefixo}-reports-api:[0-9]+$'

receivers:
  prometheus:
    config:
      global:
        scrape_interval: ${intervalo_coleta}
        scrape_timeout: 10s
      scrape_configs:
        - job_name: 'fluxo-caixa-ecs'
          file_sd_configs:
            - files:
                - '/tmp/ecs_sd_targets.yaml'
          relabel_configs:
            - source_labels: [__meta_ecs_cluster_name]
              action: replace
              target_label: ClusterName
            - source_labels: [__meta_ecs_service_name]
              action: replace
              target_label: ServiceName

  # Pré-configurado para o Passo 2 (traces OTLP -> AWS X-Ray).
  otlp:
    protocols:
      grpc:
        endpoint: 0.0.0.0:4317
      http:
        endpoint: 0.0.0.0:4318

processors:
  memory_limiter:
    check_interval: 5s
    limit_mib: 384
    spike_limit_mib: 64

  batch:
    timeout: 30s
    send_batch_size: 1000

  # Remove atributos que possam conter query strings ou dados sensíveis (PRD §8).
  attributes/sanitizar_prd8:
    actions:
      - key: url.query
        action: delete
      - key: http.target
        action: delete
      - key: db.statement
        action: delete

exporters:
  awsemf:
    region: '${regiao}'
    namespace: '${namespace_metricas}'
    log_group_name: '${log_group_emf}'
    log_stream_name: 'adot-emf'
    dimension_rollup_option: 'NoDimensionRollup'
    metric_declarations:
      - dimensions: [[application, area]]
        metric_name_selectors:
          - '^jvm_memory_(used|max)_bytes$'
      - dimensions: [[application]]
        metric_name_selectors:
          - '^(jvm_gc_pause_seconds.*|jvm_threads_live_threads|process_cpu_usage|system_cpu_usage)$'
      - dimensions: [[application, uri, method, status], [application, outcome], [application]]
        metric_name_selectors:
          - '^http_server_requests_seconds_(count|sum|max)$'
      - dimensions: [[application, uri, method, status, le]]
        metric_name_selectors:
          - '^http_server_requests_seconds_bucket$'
      - dimensions: [[application, pool], [application]]
        metric_name_selectors:
          - '^hikaricp_connections_.*$'
      - dimensions: [[application, tipo, idempotente]]
        metric_name_selectors:
          - '^lancamentos_registrados_total$'
      - dimensions: [[application, idempotente]]
        metric_name_selectors:
          - '^lancamentos_estornados_total$'
      - dimensions: [[application]]
        metric_name_selectors:
          - '^outbox_(pendentes|espera_seconds|falhos|publicados_total|retentativas_total|lote_duracao_seconds.*|cdc_atraso_bytes|cdc_retido_bytes)$'
      - dimensions: [[application, tipo]]
        metric_name_selectors:
          - '^outbox_modo$'
      - dimensions: [[application]]
        metric_name_selectors:
          - '^consolidacao_(atraso_seconds.*|duracao_seconds.*|dlq_total)$'
      - dimensions: [[application, resultado]]
        metric_name_selectors:
          - '^consolidacao_processados_total$'
      - dimensions: [[application, motivo]]
        metric_name_selectors:
          - '^consolidacao_retentativas_total$'
      - dimensions: [[application, resultado]]
        metric_name_selectors:
          - '^relatorio_cache_total$'
      - dimensions: [[application]]
        metric_name_selectors:
          - '^exportacoes_(solicitadas_total|duracao_seconds.*)$'
      - dimensions: [[application, resultado]]
        metric_name_selectors:
          - '^exportacoes_processadas_total$'

  awsxray:
    region: '${regiao}'

service:
  extensions: [health_check, ecs_observer]
  pipelines:
    metrics:
      receivers: [prometheus]
      processors: [memory_limiter, batch]
      exporters: [awsemf]
    traces:
      receivers: [otlp]
      processors: [memory_limiter, attributes/sanitizar_prd8, batch]
      exporters: [awsxray]
