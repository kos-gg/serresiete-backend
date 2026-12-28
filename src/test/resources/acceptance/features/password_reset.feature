Feature: Password reset

  Background:
    Given "sanxei" is registered with password "test-password1" and role "user"
    And the email of "sanxei" is "sanxei@kos.gg"
    And "service" has a valid token with activities "request password reset"

  Scenario: Someone who forgot their password asks for another with their email
    When they request a password reset for "SanXei@kos.gg"
    Then the response status is 202
    And a password reset is pending for "sanxei"

  Scenario: The answer doesn't tell whether an email has an account
    When they request a password reset for "eric@kos.gg"
    Then the response status is 202
    And no password reset is pending

  Scenario: Asking twice in a row sends a single link
    When they request a password reset for "sanxei@kos.gg"
    And they request a password reset for "sanxei@kos.gg"
    And the credentials subscription processes pending events
    Then "sanxei@kos.gg" receives 1 email with the link to reset the password
