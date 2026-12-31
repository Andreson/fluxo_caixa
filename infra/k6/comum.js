import http from 'k6/http';

export const BASE = __ENV.BASE_URL || 'https://localhost:5173';
const IDP = __ENV.IDP_URL || 'https://localhost:9443/realms/fluxo-caixa';

// Só aceita certificado desconhecido na máquina local, onde a CA é gerada pelo projeto.
export const certificadoLocal = BASE.startsWith('https://localhost');

/** Usuários de desenvolvimento do realm local (infra/keycloak/README.md). */
export function entrar(usuario) {
  const r = http.post(`${IDP}/protocol/openid-connect/token`, {
    grant_type: 'password', client_id: 'postman', username: usuario, password: __ENV.SENHA || `${usuario}-dev`,
  }, { tags: { name: 'login' } });
  if (r.status !== 200) throw new Error(`Login de ${usuario} falhou: ${r.status}`);
  return r.json('access_token');
}

// O token vale 4 minutos: cada usuário virtual renova o seu.
const RENOVAR_MS = 3 * 60e3;
const tokens = {};

/** @param token o obtido no setup, em `inicio` */
export function tokenDe(usuario, token, inicio) {
  const atual = tokens[usuario] || (tokens[usuario] = { token, em: inicio });
  if (Date.now() - atual.em > RENOVAR_MS) tokens[usuario] = { token: entrar(usuario), em: Date.now() };
  return tokens[usuario].token;
}

/** Dia em America/Sao_Paulo (UTC-3, sem horário de verão), somado a `dias`. */
export function dia(dias = 0) {
  return new Date(Date.now() - 3 * 3600e3 + dias * 86400e3).toISOString().slice(0, 10);
}

/** "123.45" em centavos inteiros, para não comparar dinheiro em ponto flutuante. */
export function centavos(texto) {
  return Number(String(texto).replace('.', ''));
}

export function resumo(dados, linhas) {
  const saida = { stdout: `\n${linhas.join('\n')}\n` };
  if (__ENV.RESUMO) saida[__ENV.RESUMO] = JSON.stringify(dados.metrics);
  return saida;
}
