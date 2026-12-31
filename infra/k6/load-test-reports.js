// SC-003, NFR-002 e NFR-003: 50 consultas por segundo durante 10 minutos, com cada valor conferido.
//
//   infra/scripts/conferir_saldos.py --esperado gerente.a > /tmp/esperado.json
//   k6 run --no-usage-report -e ESPERADO=/tmp/esperado.json infra/k6/load-test-reports.js
//
// Ninguém pode registrar lançamentos na empresa durante o teste. DURACAO e TAXA encurtam um ensaio.
// Com o cache desligado (CACHE_HABILITADO=false na reports-api), use -e SEM_CACHE=true: a meta passa a 500 ms.
import http from 'k6/http';
import { Counter, Rate } from 'k6/metrics';
import { BASE, centavos, certificadoLocal, dia, entrar, resumo, tokenDe } from './comum.js';

// Linhas do PostgreSQL: { data, tipo, meio, categoria, total (centavos), quantidade }.
const USUARIO = __ENV.USUARIO || 'gerente.a';
const linhas = JSON.parse(open(__ENV.ESPERADO));
const incorretos = new Counter('valores_incorretos');
const corretas = new Rate('respostas_corretas');

export const options = {
  insecureSkipTLSVerify: certificadoLocal,
  scenarios: {
    consultas: {
      executor: 'constant-arrival-rate', rate: Number(__ENV.TAXA || 50), timeUnit: '1s',
      duration: __ENV.DURACAO || '10m', preAllocatedVUs: 50, maxVUs: 200,
    },
  },
  thresholds: {
    respostas_corretas: ['rate>=0.95'],
    valores_incorretos: ['count==0'],
    dropped_iterations: ['count==0'],
    'http_req_duration{scenario:consultas}': [`p(95)<=${__ENV.SEM_CACHE === 'true' ? 500 : 400}`],
  },
};

export function setup() {
  incorretos.add(0);
  return { em: Date.now(), token: entrar(USUARIO) };
}

function somar(filtro) {
  const s = { ENTRADA: 0, SAIDA: 0, quantidade: 0 };
  for (const l of linhas) {
    if (filtro(l)) { s[l.tipo] += l.total; s.quantidade += l.quantidade; }
  }
  return s;
}

const iguais = (item, s) => centavos(item.total_credits) === s.ENTRADA && centavos(item.total_debits) === s.SAIDA
  && centavos(item.net) === s.ENTRADA - s.SAIDA && item.count === s.quantidade;

function diasEntre(inicio, fim) {
  return (Date.parse(fim) - Date.parse(inicio)) / 86400e3 + 1;
}

function saldoDiario(itens, inicio, fim, meio) {
  return itens.length === diasEntre(inicio, fim) && itens.every((i) => {
    const s = somar((l) => l.data === i.period_start && (!meio || l.meio === meio));
    if (meio) return iguais(i, s) && i.opening_balance === null && i.closing_balance === null;
    const abertura = somar((l) => l.data < i.period_start);
    const antes = abertura.ENTRADA - abertura.SAIDA;
    return iguais(i, s) && centavos(i.opening_balance) === antes
      && centavos(i.closing_balance) === antes + s.ENTRADA - s.SAIDA;
  });
}

function porCategoria(itens, inicio, fim) {
  const nomes = new Set(linhas.filter((l) => l.data >= inicio && l.data <= fim).map((l) => l.categoria));
  return itens.length === nomes.size && itens.every((i) =>
    iguais(i, somar((l) => l.data >= inicio && l.data <= fim && l.categoria === i.category_name)));
}

export default function ({ token, em }) {
  const recuo = Math.floor(Math.random() * 30);
  const inicio = dia(-recuo);
  const fim = dia(-Math.floor(Math.random() * (recuo + 1)));
  const sorteio = Math.random();
  const meio = sorteio >= 0.6 && sorteio < 0.8 ? 'PIX' : null;
  const rota = sorteio < 0.8 ? 'daily-balance' : 'by-category';
  const url = `${BASE}/api/reports/v1/reports/${rota}?start_date=${inicio}&end_date=${fim}`
    + (meio ? `&payment_method_code=${meio}` : '');
  const r = http.get(url, { headers: { Authorization: `Bearer ${tokenDe(USUARIO, token, em)}` }, tags: { name: rota } });
  if (r.status !== 200) { corretas.add(false); return; } // falha explícita

  let certo = false;
  try {
    const { items, freshness } = r.json();
    certo = freshness.status === 'ATUALIZADO'
      && (rota === 'by-category' ? porCategoria(items, inicio, fim) : saldoDiario(items, inicio, fim, meio));
  } catch (_) { /* corpo inesperado conta como valor incorreto */ }
  corretas.add(certo);
  if (!certo) incorretos.add(1);
}

export function handleSummary(dados) {
  const m = dados.metrics;
  const t = m['http_req_duration{scenario:consultas}'].values;
  return resumo(dados, [
    `Consultas: ${m.iterations.values.count} (${m.iterations.values.rate.toFixed(1)}/s)`,
    `Corretas: ${(m.respostas_corretas.values.rate * 100).toFixed(2)}% | valores incorretos: ${m.valores_incorretos.values.count}`,
    `Tempo: mediana ${t.med.toFixed(0)} ms, 95% em até ${t['p(95)'].toFixed(0)} ms, máximo ${t.max.toFixed(0)} ms`,
  ]);
}
