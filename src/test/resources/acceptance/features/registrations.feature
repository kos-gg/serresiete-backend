Feature: Registrations

  Background:
    Given "service" has a valid token with activities "request registration"

  Scenario: Someone without an account can request one with their email
    When they request a registration for "SanXei@kos.gg"
    Then the response status is 202
    And the requested registrations are "sanxei@kos.gg"

  Scenario: Requesting a registration twice answers the same and stores it once
    When they request a registration for "sanxei@kos.gg"
    And they request a registration for "sanxei@kos.gg"
    Then the response status is 202
    And the requested registrations are "sanxei@kos.gg"

  Scenario: An invalid email is rejected
    When they request a registration for "sanxei"
    Then the response status is 400
