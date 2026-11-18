package com.elaina.search.github;

import java.time.Duration;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.app.GithubProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.vo.user.GitHubUserInfo;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * GitHub OAuth 客户端：code 换 token、token 换用户信息
 * 安全要求：secret 不落日志；token 用后即弃；请求超时熔断
 *
 * @author elaina
 */
@Component
@Slf4j
public class GitHubApiClient {

    private static final String TOKEN_URL = "https://github.com/login/oauth/access_token";
    private static final String USER_URL = "https://api.github.com/user";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final GithubProperties githubProperties;

    private final RestClient restClient;

    public GitHubApiClient(GithubProperties githubProperties) {
        this.githubProperties = githubProperties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) TIMEOUT.toMillis());
        factory.setReadTimeout((int) TIMEOUT.toMillis());
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    /**
     * 授权码换取 access_token 并拉取用户信息（token 不返回、不存储）
     */
    public GitHubUserInfo fetchUserInfo(String code) {
        String accessToken = fetchAccessToken(code);
        try {
            GitHubApiUser user = restClient.get()
                    .uri(USER_URL)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .retrieve()
                    .body(GitHubApiUser.class);
            if (user == null || user.id() == null) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "获取 GitHub 用户信息失败");
            }
            return new GitHubUserInfo(String.valueOf(user.id()), user.login(), user.avatarUrl(), user.bio());
        } finally {
            // 安全要求：token 仅在本次请求栈内使用，方法结束即失去引用，不入库、不缓存、不打日志
        }
    }

    private String fetchAccessToken(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", githubProperties.getClientId());
        form.add("client_secret", githubProperties.getClientSecret());
        form.add("code", code);
        form.add("redirect_uri", githubProperties.getRedirectUri());
        GitHubTokenResponse response = restClient.post()
                .uri(TOKEN_URL)
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(GitHubTokenResponse.class);
        if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
            log.warn("github oauth token exchange failed, error={}", response == null ? "empty" : response.error());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "GitHub 登录失败，请稍后重试");
        }
        return response.accessToken();
    }

    /**
     * GitHub token 响应（仅内部使用）
     */
    record GitHubTokenResponse(@JsonProperty("access_token") String accessToken,
                               @JsonProperty("token_type") String tokenType,
                               @JsonProperty("error") String error) {
    }

    /**
     * GitHub /user 接口响应（仅取所需字段）
     */
    record GitHubApiUser(Long id, String login, String avatarUrl, String bio) {
    }
}
