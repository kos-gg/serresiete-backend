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
    And the password resets subscription processes pending events
    Then "sanxei@kos.gg" receives 1 email with the link to reset the password

  Scenario: The link of the email changes the password once and closes the open sessions
    Given they login with username "sanxei" and password "test-password1"
    And "service" has a valid token with activities "request password reset, complete password reset"
    When they request a password reset for "sanxei@kos.gg"
    And the password resets subscription processes pending events
    Then "sanxei@kos.gg" receives 1 email with the link to reset the password
    When they reset the password to "short"
    Then the response status is 400
    When they reset the password to "another-password1"
    Then the response status is 204
    When they reset the password to "yet-another-password1"
    Then the response status is 404
    When they refresh their access token
    Then the response status is 401
    When they login with username "sanxei" and password "test-password1"
    Then the response status is 401
    When they login with username "sanxei" and password "another-password1"
    Then the response status is 200
