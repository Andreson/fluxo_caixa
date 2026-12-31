// Mesmos papéis e usuários de infra/mongo/init-replica-usuarios.sh. No DocumentDB, eles ficam sempre
// no banco admin. Pode ser repetido: também serve para aplicar senhas trocadas.
const banco = "fluxo_caixa";
const admin = db.getSiblingDB("admin");
const projecoes = ["controle_consolidacao", "saldo_diario_consolidado", "totais_diarios",
  "extrato_lancamentos", "eventos_processados"];
const proprias = ["jobs_exportacao", "auditoria_leitura"];
const em = (colecoes, actions) => colecoes.map(collection => ({ resource: { db: banco, collection }, actions }));
const escrita = ["find", "insert", "update", "createCollection", "createIndex", "listIndexes"];

function papel(role, privileges) {
  if (admin.getRole(role)) admin.updateRole(role, { privileges, roles: [] });
  else admin.createRole({ role, privileges, roles: [] });
}
function usuario(uri, role) {
  const [, user, pwd] = uri.match(/^mongodb(?:\+srv)?:\/\/([^:]+):([^@]+)@/).map(decodeURIComponent);
  const roles = [{ role, db: "admin" }];
  if (admin.getUser(user)) admin.updateUser(user, { pwd, roles });
  else admin.createUser({ user, pwd, roles });
}

papel("consolidacao", em(projecoes, escrita));
papel("relatorios", [...em(projecoes, ["find"]), ...em(proprias, escrita)]);
usuario(process.env.CONSOLIDATION_MONGO_URI, "consolidacao");
usuario(process.env.REPORTS_MONGO_URI, "relatorios");
print("DocumentDB pronto");
