package br.com.escolaDuartina.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import br.com.escolaDuartina.dto.AtualizacaoRepositorioResposta;
import br.com.escolaDuartina.dto.AtualizacaoProgressoResposta;

@Service
public class GitHubAtualizacaoService {
	private final Path frontendPath;
	private final Path backendPath;

	public GitHubAtualizacaoService(
			@Value("${app.updates.frontend-path}") String frontendPath,
			@Value("${app.updates.backend-path}") String backendPath) {
		this.frontendPath = Path.of(frontendPath);
		this.backendPath = Path.of(backendPath);
	}

	public List<AtualizacaoRepositorioResposta> verificar() {
		return List.of(
				verificarRepositorio("Aplicação Angular", "EscolaDuartinaFront", frontendPath),
				verificarRepositorio("API Spring", "ProjetoEscola", backendPath));
	}

	public List<AtualizacaoRepositorioResposta> atualizar(Consumer<AtualizacaoProgressoResposta> progresso) {
		var resultados = new java.util.ArrayList<AtualizacaoRepositorioResposta>();
		progresso.accept(new AtualizacaoProgressoResposta(0, "", "Iniciando atualização dos projetos...", false, false, List.of()));
		resultados.add(atualizarRepositorio("Aplicação Angular", "EscolaDuartinaFront", frontendPath, 0, progresso));
		resultados.add(atualizarRepositorio("API Spring", "ProjetoEscola", backendPath, 50, progresso));
		return List.copyOf(resultados);
	}

	private AtualizacaoRepositorioResposta verificarRepositorio(String nome, String repositorioEsperado, Path diretorio) {
		String branch = executarGit(diretorio, "branch", "--show-current");
		if (branch.isBlank()) {
			throw new IllegalStateException("O checkout de " + repositorioEsperado + " está em detached HEAD.");
		}

		String urlRemota = executarGit(diretorio, "remote", "get-url", "origin");
		RepositorioGitHub githubRepo = interpretarRemoto(urlRemota);
		if (!repositorioEsperado.equalsIgnoreCase(githubRepo.repo())) {
			throw new IllegalStateException("O remoto origin de " + repositorioEsperado
					+ " aponta para outro repositório: " + urlRemota);
		}

		// O fetch atualiza origin/<branch> e usa as credenciais SSH/Git configuradas nesta máquina.
		executarGit(diretorio, "fetch", "--quiet", "origin", branch);
		String refRemota = "origin/" + branch;
		String localCommit = executarGit(diretorio, "rev-parse", "HEAD");
		String remotoCommit = executarGit(diretorio, "rev-parse", refRemota);
		int commitsFaltando = Integer.parseInt(executarGit(diretorio, "rev-list", "--count", "HEAD.." + refRemota));
		String[] detalhesCommit = executarGit(diretorio, "log", "-1", "--format=%s%n%cI", refRemota).split("\\R", 2);
		String mensagem = detalhesCommit.length > 0 ? detalhesCommit[0] : "";
		String data = detalhesCommit.length > 1 ? detalhesCommit[1] : "";

		return new AtualizacaoRepositorioResposta(nome, githubRepo.owner(), githubRepo.repo(), branch,
				localCommit, remotoCommit, mensagem, data, commitsFaltando, false,
				commitsFaltando == 0 ? "Já está atualizado." : "Há commits novos disponíveis.");
	}

	private AtualizacaoRepositorioResposta atualizarRepositorio(String nome, String repoEsperado, Path diretorio, int inicioPercentual,
			Consumer<AtualizacaoProgressoResposta> progresso) {
		progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual, nome,
				"Consultando o repositório remoto...", false, false, List.of()));
		AtualizacaoRepositorioResposta antes = null;
		try {
			antes = verificarRepositorio(nome, repoEsperado, diretorio);
			progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual + 25, nome,
					antes.quantidadeNovosCommits() == 0 ? "Nenhum commit pendente." : "Download dos commits concluído. Aplicando mudanças...",
					false, false, List.of()));
			if (antes.quantidadeNovosCommits() == 0) {
				progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual + 50, nome,
						"Repositório já estava atualizado.", false, false, List.of()));
				return antes;
			}

			String refRemota = "origin/" + antes.branch();
			executarGit(diretorio, "merge", "--ff-only", "--autostash", refRemota);
			progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual + 45, nome,
					"Mudanças aplicadas. Finalizando...", false, false, List.of()));
			var depois = new AtualizacaoRepositorioResposta(antes.nome(), antes.owner(), antes.repo(), antes.branch(),
					antes.remotoCommit(), antes.remotoCommit(), antes.mensagem(), antes.data(), 0, true, "Atualizado com sucesso.");
			progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual + 50, nome,
					"Atualização concluída.", false, false, List.of()));
			return depois;
		} catch (RuntimeException e) {
			String commitLocal = tentarExecutarGit(diretorio, "rev-parse", "HEAD");
			String commitRemoto = antes == null ? "" : antes.remotoCommit();
			int pendentes = antes == null ? 0 : commitLocal.equals(commitRemoto) ? 0 : antes.quantidadeNovosCommits();
			String detalhe = antes != null && commitLocal.equals(commitRemoto)
					? "O commit remoto foi aplicado, mas há alterações locais que o Git não conseguiu reaplicar sem conflito."
					: "O Git bloqueou a atualização para proteger alterações locais.";
			var falha = new AtualizacaoRepositorioResposta(nome, "FabricioLittleFumas", repoEsperado,
					antes == null ? "" : antes.branch(), commitLocal, commitRemoto,
					antes == null ? "" : antes.mensagem(), antes == null ? "" : antes.data(),
					pendentes, false, "Não foi possível atualizar. " + detalhe + " " + e.getMessage());
			progresso.accept(new AtualizacaoProgressoResposta(inicioPercentual + 50, nome,
					falha.resultado(), false, true, List.of()));
			return falha;
		}
	}

	private String tentarExecutarGit(Path diretorio, String... argumentos) {
		try {
			return executarGit(diretorio, argumentos);
		} catch (RuntimeException ignored) {
			return "";
		}
	}

	private String executarGit(Path diretorio, String... argumentos) {
		try {
			var comando = new java.util.ArrayList<String>();
			comando.add("git");
			comando.add("-C");
			comando.add(diretorio.toString());
			comando.addAll(List.of(argumentos));
			ProcessBuilder builder = new ProcessBuilder(comando).redirectErrorStream(true);
			builder.environment().put("GIT_TERMINAL_PROMPT", "0");
			builder.environment().put("GCM_INTERACTIVE", "never");
			Process processo = builder.start();
			var leituraSaida = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
				try {
					return new String(processo.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
				} catch (IOException e) {
					throw new java.util.concurrent.CompletionException(e);
				}
			});
			if (!processo.waitFor(60, TimeUnit.SECONDS)) {
				processo.destroyForcibly();
				throw new IllegalStateException("Tempo esgotado ao consultar o Git em " + diretorio);
			}
			String saida = leituraSaida.join();
			if (processo.exitValue() != 0) {
				throw new IllegalStateException("Falha ao consultar o repositório Git em " + diretorio + ": " + saida);
			}
			return saida;
		} catch (IOException e) {
			throw new IllegalStateException("Git não está disponível para consultar " + diretorio, e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("A consulta Git foi interrompida.", e);
		}
	}

	private RepositorioGitHub interpretarRemoto(String remoto) {
		String normalizado = remoto.trim().replaceAll("\\.git$", "");
		String caminho;
		if (normalizado.startsWith("git@github.com:")) {
			caminho = normalizado.substring("git@github.com:".length());
		} else if (normalizado.startsWith("https://github.com/")) {
			caminho = normalizado.substring("https://github.com/".length());
		} else if (normalizado.startsWith("ssh://git@github.com/")) {
			caminho = normalizado.substring("ssh://git@github.com/".length());
		} else {
			throw new IllegalStateException("O remoto origin precisa apontar para um repositório GitHub: " + remoto);
		}
		String[] partes = caminho.split("/");
		if (partes.length != 2) {
			throw new IllegalStateException("Não foi possível identificar owner e repositório no remoto: " + remoto);
		}
		return new RepositorioGitHub(partes[0], partes[1]);
	}

	private record RepositorioGitHub(String owner, String repo) {}
}
