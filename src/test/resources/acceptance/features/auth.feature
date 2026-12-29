Feature: Authentication

  Scenario: Authenticated user can access protected endpoints
    Given "sanxei" has a valid token with activities "get any activities"
    When they request GET "/api/activities"
    Then the response status is 200

  Scenario: User can login with valid credentials and access a protected endpoint
    Given "sanxei" is registered with password "test-password" and role "admin"
    And role "admin" has activities "get any activities"
    When they login with username "sanxei" and password "test-password"
    Then the response status is 200
    And the response contains an access token and a refresh token
    When they request GET "/api/activities"
    Then the response status is 200

  Scenario: User can refresh their access token after logging in
    Given "sanxei" is registered with password "test-password" and role "admin"
    And they login with username "sanxei" and password "test-password"
    When they refresh their access token
    Then the response status is 200
    And the response contains a new access token

  Scenario: Refresh token stops working after logout
    Given "sanxei" is registered with password "test-password" and role "admin"
    And role "admin" has activities "logout"
    And they login with username "sanxei" and password "test-password"
    When they logout
    Then the response status is 200
    When they refresh their access token
    Then the response status is 401

  Scenario: The case of the user name doesn't matter to login
    Given "sanxei" is registered with password "test-password" and role "admin"
    And role "admin" has activities "get any activities"
    When they login with username "SanXei" and password "test-password"
    Then the response status is 200
    When they request GET "/api/activities"
    Then the response status is 200

  Scenario: Changing a password closes the user's sessions
    Given "sanxei" is registered with password "test-password" and role "user"
    And they login with username "sanxei" and password "test-password"
    When an admin changes the password of "sanxei" to "new-password1"
    Then the response status is 204
    When they refresh their access token
    Then the response status is 401
    When they login with username "sanxei" and password "new-password1"
    Then the response status is 200

  Scenario: A user changes their own password, which closes their sessions
    Given "sanxei" is registered with password "test-password" and role "user"
    And role "user" has activities "change own password"
    And they login with username "sanxei" and password "test-password"
    When they change their password from "wrong-password" to "new-password1"
    Then the response status is 400
    When they change their password from "test-password" to "new-password1"
    Then the response status is 204
    When they refresh their access token
    Then the response status is 401
    When they login with username "sanxei" and password "test-password"
    Then the response status is 401
    When they login with username "sanxei" and password "new-password1"
    Then the response status is 200

  Scenario: Deleting a user closes their sessions
    Given "sanxei" is registered with password "test-password" and role "user"
    And they login with username "sanxei" and password "test-password"
    When an admin deletes the user "sanxei"
    Then the response status is 204
    When they refresh their access token
    Then the response status is 401

  Scenario: Deleting a user removes their roles
    Given "sanxei" is registered with password "test-password" and role "admin"
    When an admin deletes the user "sanxei"
    Then the response status is 204
    And "sanxei" has no roles

  Scenario: Refresh token that was never issued is rejected
    Given "sanxei" is registered with password "test-password" and role "admin"
    And "sanxei" holds a signed refresh token that was never issued
    When they refresh their access token
    Then the response status is 401

  Scenario: Non-expiring token is rejected for a user without the service role
    Given "sanxei" is registered with password "test-password" and role "admin"
    And "sanxei" has a non-expiring token with activities "get any activities"
    When they request GET "/api/activities"
    Then the response status is 401

  Scenario: Non-expiring token that was never issued is rejected for a service user
    Given "bot" is registered with password "test-password" and role "service"
    And "bot" has a non-expiring token with activities "get any activities"
    When they request GET "/api/activities"
    Then the response status is 401

  Scenario: The last service token of an account is accepted
    Given "bot" is registered with password "test-password" and role "service"
    And role "service" has activities "get any activities"
    When an admin creates a service token for "bot"
    Then the response status is 201
    Given "bot" uses the service token just created
    When they request GET "/api/activities"
    Then the response status is 200

  Scenario: A new service token revokes the previous one of the account
    Given "bot" is registered with password "test-password" and role "service"
    And "bot" has a service token with activities "get any activities"
    When they request GET "/api/activities"
    Then the response status is 200
    When an admin creates a service token for "bot"
    And they request GET "/api/activities"
    Then the response status is 401

  Scenario: Unauthenticated request is rejected
    Given the request has no authentication
    When they request GET "/api/activities"
    Then the response status is 401

  Scenario: Expired token is rejected
    Given "sanxei" has an expired token
    When they request GET "/api/activities"
    Then the response status is 401

  Scenario: Refresh token cannot be used to access protected endpoints
    Given "sanxei" has a refresh token
    When they request GET "/api/activities"
    Then the response status is 401

  Scenario: Login with an incorrect password is rejected
    Given "sanxei" is registered with password "test-password" and role "admin"
    When they login with username "sanxei" and password "wrong-password"
    Then the response status is 401

  Scenario: Login with an unknown username is rejected
    When they login with username "ghost" and password "whatever"
    Then the response status is 401
