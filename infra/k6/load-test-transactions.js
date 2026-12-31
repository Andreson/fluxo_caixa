// Carga de registro. MODO=bloqueio (padrão) ou MODO=continuo.
//
// bloqueio: a cada segundo, 20 registros simultâneos. Primeiro todos na mesma empresa, depois divididos entre
//   duas. A diferença de tempo é o custo da fila por empresa (research D1).
// continuo: TAXA registros por segundo durante DURACAO; usado por infra/scripts/teste-isolamento.sh.
//
//   k6 run --no-usage-report infra/k6/load-test-transactions.js
//
// Os lançamentos ficam no banco, pois nunca são apagados. Cada entrada tem uma saída igual, então o saldo não muda.
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter, Rate } from 'k6/metrics';
import { BASE, certificadoLocal, dia, entrar, resumo } from './comum.js';

const SIMULTANEOS = 20;
const CONTINUO = __ENV.MODO === 'continuo';
const DURACAO = __ENV.DURACAO || '1m';
const confirmados = new Counter('confirmados');
const confirmacao = new Rate('taxa_confirmacao');

const rajada = (funcao, inicio) => ({
  executor: 'constant-arrival-rate', rate: 1, timeUnit: '1s', duration: DURACAO, startTime: inicio,
  preAllocatedVUs: 5, maxVUs: 30, exec: funcao,
});

export const options = {
  insecureSkipTLSVerify: certificadoLocal,
  batch: SIMULTANEOS,
  batchPerHost: SIMULTANEOS,
  scenarios: CONTINUO ? {
    continuo: {
      executor: 'constant-arrival-rate', rate: Number(__ENV.TAXA || 2), timeUnit: '1s', duration: DURACAO,
      preAllocatedVUs: 5, maxVUs: 50, exec: 'continuo',
    },
  } : { uma_empresa: rajada('umaEmpresa', '0s'), duas_empresas: rajada('duasEmpresas', DURACAO) },
  thresholds: {
    taxa_confirmacao: ['rate==1'],
    dropped_iterations: ['count==0'],
    ...(CONTINUO ? {} : {
      'http_req_duration{scenario:uma_empresa,name:registro}': ['p(95)>=0'],
      'http_req_duration{scenario:duas_empresas,name:registro}': ['p(95)>=0'],
    }),
  },
};

function cadastro(caminho, token) {
  return http.get(`${BASE}/api/core/v1/${caminho}`, { headers: { Authorization: `Bearer ${token}` } }).json();
}

export function setup() {
  return ['operador.b', 'operador.a'].map((usuario) => {
    const token = entrar(usuario);
    return {
      usuario, token,
      categoria: cadastro('categories?active=true', token).find((c) => c.name === 'Vendas').id,
      meio: cadastro('payment-methods', token)[0].id,
    };
  });
}

// O token vale 15 minutos e o teste de falha dura 30: cada usuário virtual renova o seu.
const tokens = {};
function tokenDe({ usuario, token }) {
  const atual = tokens[usuario] || (tokens[usuario] = { token, em: exec.scenario.startTime });
  if (Date.now() - atual.em > 10 * 60e3) tokens[usuario] = { token: entrar(usuario), em: Date.now() };
  return tokens[usuario].token;
}

function pedido(empresa, n) {
  return ['POST', `${BASE}/api/core/v1/transactions`, JSON.stringify({
    type: n % 2 ? 'SAIDA' : 'ENTRADA',
    amount: ((Math.floor(n / 2) % 9000 + 100) / 100).toFixed(2),
    transaction_date: dia(),
    category_id: empresa.categoria,
    payment_method_id: empresa.meio,
    description: 'teste de carga',
  }), {
    headers: {
      Authorization: `Bearer ${tokenDe(empresa)}`, 'Content-Type': 'application/json',
      'Idempotency-Key': crypto.randomUUID(),
    },
    tags: { name: 'registro' },
  }];
}

function registrar(pedidos) {
  for (const r of http.batch(pedidos)) {
    confirmacao.add(r.status === 201);
    if (r.status === 201) confirmados.add(1);
  }
}

const rajadaEm = (empresas) => registrar(Array.from({ length: SIMULTANEOS }, (_, i) =>
  pedido(empresas[Math.floor(i / 2) % empresas.length], exec.scenario.iterationInTest * SIMULTANEOS + i)));

export const umaEmpresa = ([b]) => rajadaEm([b]);
export const duasEmpresas = (empresas) => rajadaEm(empresas);
export const continuo = ([b]) => registrar([pedido(b, exec.scenario.iterationInTest)]);

export function handleSummary(dados) {
  const m = dados.metrics;
  const linhas = [`Confirmados: ${m.confirmados ? m.confirmados.values.count : 0} (${(m.taxa_confirmacao.values.rate * 100).toFixed(2)}%)`];
  for (const fase of CONTINUO ? [] : ['uma_empresa', 'duas_empresas']) {
    const t = m[`http_req_duration{scenario:${fase},name:registro}`].values;
    linhas.push(`${fase}: mediana ${t.med.toFixed(0)} ms, 95% em até ${t['p(95)'].toFixed(0)} ms, máximo ${t.max.toFixed(0)} ms`);
  }
  return resumo(dados, linhas);
}
