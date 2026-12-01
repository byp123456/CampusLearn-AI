package com.campuslearn.user.service;

import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserQueryServiceImplTest {

    @Mock
    private UserMapper userMapper;

    @Test
    void nicknameOfShouldReturnEmptyWhenUserMissing() {
        when(userMapper.selectById(1L)).thenReturn(null);

        assertThat(new UserQueryServiceImpl(userMapper).nicknameOf(1L)).isEmpty();
    }

    @Test
    void nicknameOfShouldReturnNickname() {
        User user = new User();
        user.setId(1L);
        user.setNickname("Alice");
        when(userMapper.selectById(1L)).thenReturn(user);

        assertThat(new UserQueryServiceImpl(userMapper).nicknameOf(1L)).contains("Alice");
    }

    @Test
    void nicknamesOfShouldBatchQuery() {
        User first = new User();
        first.setId(1L);
        first.setNickname("Alice");
        User second = new User();
        second.setId(2L);
        second.setNickname("Bob");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(first, second));

        Map<Long, String> result = new UserQueryServiceImpl(userMapper).nicknamesOf(List.of(1L, 2L));

        assertThat(result).containsEntry(1L, "Alice").containsEntry(2L, "Bob");
    }

    @Test
    void userIdByUsernameShouldReturnId() {
        User user = new User();
        user.setId(7L);
        user.setUsername("teacher_dev");
        when(userMapper.selectOne(any())).thenReturn(user);

        assertThat(new UserQueryServiceImpl(userMapper).userIdByUsername("teacher_dev")).contains(7L);
    }

    @Test
    void userIdByUsernameShouldReturnEmptyWhenMissingOrBlank() {
        when(userMapper.selectOne(any())).thenReturn(null);
        assertThat(new UserQueryServiceImpl(userMapper).userIdByUsername("nobody")).isEmpty();
        assertThat(new UserQueryServiceImpl(userMapper).userIdByUsername(" ")).isEmpty();
    }

    @Test
    void nicknamesOfShouldSkipEmptyInput() {
        assertThat(new UserQueryServiceImpl(userMapper).nicknamesOf(List.of())).isEmpty();
        verify(userMapper, never()).selectBatchIds(any());
    }
}

