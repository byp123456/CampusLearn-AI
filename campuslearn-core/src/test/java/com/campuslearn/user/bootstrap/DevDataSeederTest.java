package com.campuslearn.user.bootstrap;

import com.campuslearn.common.enums.Role;
import com.campuslearn.user.entity.User;
import com.campuslearn.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DevDataSeederTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private Environment environment;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);
    private DevDataSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new DevDataSeeder(userMapper, passwordEncoder, environment);
    }

    @Test
    void shouldCreateAdminWhenMissing() {
        when(userMapper.selectCount(any())).thenReturn(0L);

        seeder.seed("admin_dev", "admin_dev@example.com", Role.ADMIN, "AdminPassw0rd");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getUsername()).isEqualTo("admin_dev");
        assertThat(saved.getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getPasswordHash()).isNotEqualTo("AdminPassw0rd");
        assertThat(passwordEncoder.matches("AdminPassw0rd", saved.getPasswordHash())).isTrue();
    }

    @Test
    void shouldCreateTeacherWhenMissing() {
        when(userMapper.selectCount(any())).thenReturn(0L);

        seeder.seed("teacher_dev", "teacher_dev@example.com", Role.TEACHER, "TeacherPassw0rd");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo(Role.TEACHER);
    }

    @Test
    void shouldSkipWhenAccountExists() {
        when(userMapper.selectCount(any())).thenReturn(1L);

        seeder.seed("admin_dev", "admin_dev@example.com", Role.ADMIN, "AdminPassw0rd");

        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void shouldSkipWhenPasswordEnvMissing() {
        seeder.seed("admin_dev", "admin_dev@example.com", Role.ADMIN, "  ");

        verify(userMapper, never()).selectCount(any());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void runShouldSeedBothAccountsFromEnvironment() {
        when(environment.getProperty("DEV_ADMIN_PASSWORD")).thenReturn("AdminPassw0rd");
        when(environment.getProperty("DEV_TEACHER_PASSWORD")).thenReturn("TeacherPassw0rd");
        when(userMapper.selectCount(any())).thenReturn(0L);

        seeder.run(null);

        verify(userMapper, org.mockito.Mockito.times(2)).insert(any(User.class));
        verify(environment).getProperty(contains("DEV_ADMIN_PASSWORD"));
        verify(environment).getProperty(contains("DEV_TEACHER_PASSWORD"));
        verify(userMapper, org.mockito.Mockito.times(2)).selectCount(any());
        verify(userMapper, never()).delete(any());
    }
}
