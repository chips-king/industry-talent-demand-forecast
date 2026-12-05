package io.github.chipsking.talentforecast.user.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RoleSeparationPolicyTest {

    static Stream<Arguments> invalidRoleCombinations() {
        return Stream.of(
                Arguments.of(List.of("SYSTEM_ADMIN", "SECURITY_ADMIN")),
                Arguments.of(List.of("SYSTEM_ADMIN", "AUDITOR")),
                Arguments.of(List.of("SECURITY_ADMIN", "AUDITOR")),
                Arguments.of(List.of("SYSTEM_ADMIN", "SECURITY_ADMIN", "AUDITOR")),
                Arguments.of(List.of("AUDITOR", "TEACHER")),
                Arguments.of(List.of("AUDITOR", "DATA_ANALYST")),
                Arguments.of(List.of())
        );
    }

    @ParameterizedTest
    @MethodSource("invalidRoleCombinations")
    void ac11ShouldRejectThreeRoleConflictOrAuditorMixedWithOtherRoles(List<String> roleCodes) {
        assertThatThrownBy(() -> RoleSeparationPolicy.validateRoleAssignment(roleCodes))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus().value()).isIn(400, 409));
    }

    @Test
    void ac11ShouldAllowSingleSeparatedRoleOrBusinessRoleCombinations() {
        assertThatCode(() -> RoleSeparationPolicy.validateRoleAssignment(List.of("SYSTEM_ADMIN"))).doesNotThrowAnyException();
        assertThatCode(() -> RoleSeparationPolicy.validateRoleAssignment(List.of("SECURITY_ADMIN"))).doesNotThrowAnyException();
        assertThatCode(() -> RoleSeparationPolicy.validateRoleAssignment(List.of("AUDITOR"))).doesNotThrowAnyException();
        assertThatCode(() -> RoleSeparationPolicy.validateRoleAssignment(List.of("TEACHER", "PROGRAM_DIRECTOR"))).doesNotThrowAnyException();
    }

    @Test
    void ac11ShouldRejectGrantingWritePermissionsToAuditor() {
        assertThatThrownBy(() -> RoleSeparationPolicy.validateAccessPolicyUpdate(
                "AUDITOR",
                List.of("audit:read", "user:disable")
        )).isInstanceOf(ApiException.class);

        assertThatCode(() -> RoleSeparationPolicy.validateAccessPolicyUpdate(
                "AUDITOR",
                List.of("audit:read", "audit:export")
        )).doesNotThrowAnyException();
    }
}
