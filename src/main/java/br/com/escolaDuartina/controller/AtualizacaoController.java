package br.com.escolaDuartina.controller;

import java.util.List;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.escolaDuartina.dto.AtualizacaoRepositorioResposta;
import br.com.escolaDuartina.dto.AtualizacaoProgressoResposta;
import br.com.escolaDuartina.service.GitHubAtualizacaoService;

@RestController
@RequestMapping("/atualizacoes")
public class AtualizacaoController {
	private final GitHubAtualizacaoService atualizacaoService;

	public AtualizacaoController(GitHubAtualizacaoService atualizacaoService) {
		this.atualizacaoService = atualizacaoService;
	}

	@GetMapping
	public ResponseEntity<List<AtualizacaoRepositorioResposta>> verificar() {
		return ResponseEntity.ok(atualizacaoService.verificar());
	}

	@org.springframework.web.bind.annotation.PostMapping(path = "/atualizar/progresso", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter atualizar() {
		var emitter = new SseEmitter(0L);
		CompletableFuture.runAsync(() -> {
			try {
				List<AtualizacaoRepositorioResposta> resultados = atualizacaoService.atualizar(progresso -> enviar(emitter, progresso));
				boolean erro = resultados.stream().anyMatch(resultado -> resultado.resultado().startsWith("Não foi possível atualizar"));
				enviar(emitter, new AtualizacaoProgressoResposta(100, "", erro
						? "Atualização concluída com falhas. Consulte o resultado de cada projeto."
						: "Atualização concluída.", true, erro, resultados));
				emitter.complete();
			} catch (RuntimeException e) {
				enviar(emitter, new AtualizacaoProgressoResposta(100, "", "A atualização foi interrompida: " + e.getMessage(), true, true, List.of()));
				emitter.complete();
			}
		});
		return emitter;
	}

	private void enviar(SseEmitter emitter, AtualizacaoProgressoResposta progresso) {
		try {
			emitter.send(SseEmitter.event().name("progresso").data(progresso, MediaType.APPLICATION_JSON));
		} catch (IOException e) {
			// A operação Git segue até um estado seguro mesmo se o navegador desconectar.
		}
	}
}
