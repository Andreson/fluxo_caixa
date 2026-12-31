# Os padrões são os da "Produção inicial" de docs/decisoes/custos-aws.md.

variable "plataforma_arquivo" {
  description = "Saída \"dados\" de infra/ecs/terraform."
  type        = string
  default     = "plataforma.json"
}

variable "postgres_classe" {
  description = "Classe do RDS PostgreSQL."
  type        = string
  default     = "db.t4g.medium"
}

variable "postgres_multi_az" {
  description = "Réplica síncrona em outra zona. É o banco da verdade: use false só em homologação."
  type        = bool
  default     = true
}

variable "postgres_armazenamento_gb" {
  description = "Disco inicial. Cresce sozinho até quatro vezes este valor."
  type        = number
  default     = 50
}

variable "cdc" {
  description = "Prepara o PostgreSQL para OUTBOX_TYPE=CDC. Mudar depois da criação exige reiniciar o banco."
  type        = bool
  default     = false
}

variable "documentdb_classe" {
  description = "Classe das instâncias do DocumentDB."
  type        = string
  default     = "db.t4g.medium"
}

variable "documentdb_instancias" {
  description = "Instâncias do DocumentDB. Com duas ou mais, outra assume se a principal falhar."
  type        = number
  default     = 2
}

variable "rabbitmq_classe" {
  description = "Classe do Amazon MQ. O RabbitMQ 4 só existe em mq.m7g."
  type        = string
  default     = "mq.m7g.medium"

  validation {
    condition     = startswith(var.rabbitmq_classe, "mq.m7g.")
    error_message = "O RabbitMQ 4 no Amazon MQ exige uma classe mq.m7g."
  }
}

variable "rabbitmq_cluster" {
  description = "Três nós em zonas distintas. Com um nó, uma parada só atrasa os relatórios: o outbox guarda os eventos."
  type        = bool
  default     = false
}

variable "criar_redis" {
  description = "Use false com CACHE_HABILITADO=false."
  type        = bool
  default     = true
}

variable "redis_classe" {
  description = "Classe do ElastiCache."
  type        = string
  default     = "cache.t4g.micro"
}

variable "redis_nos" {
  description = "Nós do Redis. Com dois ou mais, há troca automática em falhas."
  type        = number
  default     = 2
}

variable "retencao_backup_dias" {
  description = "Dias de backup do PostgreSQL e do DocumentDB."
  type        = number
  default     = 7
}

variable "protecao_exclusao" {
  description = "Impede apagar os dois bancos."
  type        = bool
  default     = true
}
