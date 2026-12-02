package br.com.escolaDuartina.dto;

public record AtualizacaoRepositorioResposta(
		String nome,
		String owner,
		String repo,
		String branch,
		String localCommit,
		String remotoCommit,
		String mensagem,
		String data,
		int quantidadeNovosCommits,
		boolean atualizado,
		String resultado) {}
