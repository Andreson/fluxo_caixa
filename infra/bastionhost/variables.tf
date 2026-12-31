variable "plataforma_arquivo" {
  description = "Saída \"dados\" de infra/ecs/terraform, a mesma usada por infra/ecs/conteineres."
  type        = string
  default     = "../ecs/conteineres/plataforma.json"
}

variable "tipo" {
  description = "Tamanho da máquina, sempre ARM (t4g). Ela só repassa a conexão."
  type        = string
  default     = "t4g.nano"

  validation {
    condition     = startswith(var.tipo, "t4g.")
    error_message = "Use um tipo t4g: a imagem é ARM."
  }
}
