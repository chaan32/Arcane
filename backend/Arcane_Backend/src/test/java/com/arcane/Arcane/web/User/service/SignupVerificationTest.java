package com.arcane.Arcane.web.User.service;

import com.arcane.Arcane.riot.RiotInform.dto.RiotAccountDto;
import com.arcane.Arcane.riot.RiotInform.service.RiotApiService;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.dto.request.UserSignUpRequestDto;
import com.arcane.Arcane.web.User.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SignupVerificationTest {
    private final UserRepository users = mock(UserRepository.class);
    private final RiotApiService riot = mock(RiotApiService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final UserService service = new UserService(users, null, riot, encoder, null);

    @Test
    void ignoresClientVerificationAndOnlyStoresTheRiotIdentity() throws Exception {
        var request = new ObjectMapper().readValue("""
                {"loginId":"tester","nickName":"Tester","loginPw":"password",
                 "gameName":"name","tagLine":"KR1","puuid":"untrusted","isPresentGameName":false}
                """, UserSignUpRequestDto.class);
        var account = new RiotAccountDto();
        account.setPuuid("riot-verified-id");
        account.setGameName("Name");
        account.setTagLine("KR1");
        when(riot.getSummonerInfo("name", "KR1")).thenReturn(account);
        when(encoder.encode("password")).thenReturn("password-hash");
        service.enroll(request);
        var user = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(user.capture());
        assertThat(user.getValue().getPuuid()).isEqualTo("riot-verified-id");
        assertThat(user.getValue().getGameName()).isEqualTo("Name");
    }

    @Test
    void checksDuplicateNicknameOnTheServerBeforeCallingRiot() {
        var request = new UserSignUpRequestDto();
        request.setLoginId("tester");
        request.setNickName("Tester");
        request.setLoginPw("password");
        when(users.findByNickName("Tester")).thenReturn(Optional.of(User.builder().build()));
        assertThatThrownBy(() -> service.enroll(request)).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("이미 사용 중인 닉네임");
        verifyNoInteractions(riot);
        verify(users, never()).saveAndFlush(any());
    }
}
