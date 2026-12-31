package br.com.fluxocaixa.core.domain.model;

import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** Dados financeiros de um lançamento, já validados e normalizados. */
public record Lancamento(
        TipoLancamento tipo, StatusLancamento status, BigDecimal valor, LocalDate data, String descricao) {

    private static final BigDecimal VALOR_MAXIMO = new BigDecimal("9999999999999.99");
    private static final int DESCRICAO_MAXIMA = 200;
    private static final int DIAS_RETROATIVOS = 7;

    /** @param hoje dia corrente no fuso da empresa */
    public static Lancamento registrar(
            TipoLancamento tipo, BigDecimal valor, LocalDate data, String descricao, LocalDate hoje) {
        Objects.requireNonNull(tipo, "tipo");
        Objects.requireNonNull(data, "data");
        return new Lancamento(
                tipo, StatusLancamento.LIQUIDADO, validarValor(valor), validarData(data, hoje),
                normalizarDescricao(descricao));
    }

    public static String normalizarDescricao(String descricao) {
        if (descricao == null || descricao.isBlank()) {
            return null;
        }
        String limpa = descricao.strip();
        if (limpa.length() > DESCRICAO_MAXIMA) {
            throw new RegraNegocioException("descricao-invalida", "A descrição deve ter até 200 caracteres.");
        }
        return limpa;
    }

    private static BigDecimal validarValor(BigDecimal valor) {
        Objects.requireNonNull(valor, "valor");
        if (valor.signum() <= 0) {
            throw new RegraNegocioException("valor-invalido", "O valor deve ser maior que zero.");
        }
        if (valor.stripTrailingZeros().scale() > 2) {
            throw new RegraNegocioException("valor-invalido", "O valor deve ter no máximo 2 casas decimais.");
        }
        if (valor.compareTo(VALOR_MAXIMO) > 0) {
            throw new RegraNegocioException("valor-invalido", "O valor excede o máximo permitido.");
        }
        return valor.setScale(2);
    }

    private static LocalDate validarData(LocalDate data, LocalDate hoje) {
        if (data.isAfter(hoje)) {
            throw new RegraNegocioException("data-invalida", "A data do lançamento não pode ser futura.");
        }
        if (data.isBefore(hoje.minusDays(DIAS_RETROATIVOS))) {
            throw new RegraNegocioException("data-invalida", "A data do lançamento deve ser de até 7 dias atrás.");
        }
        return data;
    }
}
