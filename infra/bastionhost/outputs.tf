output "instancia" {
  description = "Código da máquina, usado nos comandos do README."
  value       = aws_instance.bastion.id
}

output "tuneis" {
  description = "Comandos que abrem os túneis, um em cada terminal."
  value = {
    for banco, portas in { postgres = [5432, 15432], mongo = [27017, 27018] } : banco => join(" ", [
      "aws ssm start-session --region ${local.plataforma.regiao} --target ${aws_instance.bastion.id}",
      "--document-name AWS-StartPortForwardingSessionToRemoteHost",
      "--parameters host=${banco}.${local.plataforma.prefixo}.interno,portNumber=${portas[0]},localPortNumber=${portas[1]}",
    ])
  }
}
