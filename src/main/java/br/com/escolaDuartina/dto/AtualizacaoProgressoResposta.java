package br.com.escolaDuartina.dto;

import java.util.List;

public record AtualizacaoProgressoResposta(
		int percentual,
		String repositorio,
		String mensagem,
		boolean concluido,
		boolean erro,
		List<AtualizacaoRepositorioResposta> resultados) {}
