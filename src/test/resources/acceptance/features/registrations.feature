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

  Scenario: An admin approves and rejects several registrations at once
    Given they request a registration for "sanxei@kos.gg"
    And they request a registration for "eric@kos.gg"
    And they request a registration for "spam1@kos.gg"
    And they request a registration for "spam2@kos.gg"
    And "admin" has a valid token with activities "get registrations, manage registrations"
    When they approve the registrations of "sanxei@kos.gg, eric@kos.gg"
    Then the response status is 200
    And the approved registrations are "sanxei@kos.gg, eric@kos.gg"
    When they reject the registrations of "spam1@kos.gg, spam2@kos.gg"
    Then the response status is 204
    And the requested registrations are "sanxei@kos.gg, eric@kos.gg"

  Scenario: The service token can't review registrations
    Given they request a registration for "sanxei@kos.gg"
    When they approve the registrations of "sanxei@kos.gg"
    Then the response status is 403
