package com.arcane.Arcane.web.User.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserSignUpRequestDto {
    @NotBlank
    @Size(max = 255)
    private String loginId;
    @NotBlank
    @Size(max = 72)
    private String loginPw;
    @NotBlank
    @Size(max = 100)
    private String gameName;
    @NotBlank
    @Size(max = 20)
    private String tagLine;
    @NotBlank
    @Size(max = 20)
    private String nickName;
    @Data
    public static class LoginIdRequestDto {
        private String loginId;
    }

    @Data
    public static class NickNameRequestDto {
        private String nickName;
    }
}
