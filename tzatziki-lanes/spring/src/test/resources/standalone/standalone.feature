Feature: the lanes in a project that has none of the steps of Tzatziki

  Scenario Outline: the scenarios running at the same time are isolated: <name>
    Given all the lanes are running a scenario
    And the greeting is mocked with hello-<name>
    When the user <name> is created
    And all the lanes are running a scenario
    Then the only user is <name>
    And the greeting is hello-<name>

    Examples:
      | name  |
      | alice |
      | bob   |
      | carol |
      | dave  |
      | erin  |
      | frank |
      | grace |
      | heidi |

  Scenario Outline: the messages are received in the lane of the scenario: <name>
    When the user <name> is published
    Then the only user is <name>

    Examples:
      | name  |
      | ivan  |
      | judy  |
      | mike  |
      | nancy |

  Scenario Outline: a thread of the scenario never executes another one while it is waiting: <n>
    When the step uses a parallel stream
    And the user u<n> is created
    Then the only user is u<n>

    Examples:
      | n  |
      | 1  |
      | 2  |
      | 3  |
      | 4  |
      | 5  |
      | 6  |
      | 7  |
      | 8  |
      | 9  |
      | 10 |
      | 11 |
      | 12 |

  @isolated
  Scenario: a scenario can still run alone
    Then this scenario is alone
