Feature: scenarios mocking the same url at the same time

  Scenario Outline: a RestTemplate gets the mock of its own scenario (<name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    Then calling "/rest-template-remote-hello" returns "Hello <name>"

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: a RestClient configured with the url of the mocks gets the mock of its own scenario (<name>)
    Given that calling "/greeting" will return "Hello <name>"
    Then calling "/parallel/rest-client" returns "Hello <name>"

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: a client which is not a bean gets the mock of its own scenario (<client>, <name>)
    Given that calling "/greeting" will return "Hello <name>"
    Then calling "/parallel/unmanaged/<client>" returns "Hello <name>"

    Examples:
      | client | name |
      | spring | Darth |
      | spring | Luke |
      | spring | Leia |
      | jdk | Darth |
      | jdk | Luke |
      | jdk | Leia |
      | apache | Darth |
      | apache | Luke |
      | apache | Leia |
      | reactor | Darth |
      | reactor | Luke |
      | reactor | Leia |

  Scenario Outline: the application knows the scenario calling it with its own client (<client>, <name>)
    Given that calling "/greeting" will return "Hello <name>"
    Then our <client> client gets "Hello <name>" from "/parallel/rest-client"

    Examples:
      | client | name |
      | rest-assured | Darth |
      | rest-assured | Luke |
      | rest-assured | Leia |
      | spring | Darth |
      | spring | Luke |
      | spring | Leia |
      | apache | Darth |
      | apache | Luke |
      | apache | Leia |
      | jdk | Darth |
      | jdk | Luke |
      | jdk | Leia |
      | url-connection | Darth |
      | url-connection | Luke |
      | url-connection | Leia |
      | web-client | Darth |
      | web-client | Luke |
      | web-client | Leia |
      | reactor | Darth |
      | reactor | Luke |
      | reactor | Leia |

  Scenario Outline: the ExecutorService beans carry the lane (<name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    Then calling "/parallel/executor-service" returns "Hello <name>"

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: the thread pools which are not beans carry the lane (<pool>, <name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    Then calling "/parallel/private-pool/<pool>" returns "Hello <name>"

    Examples:
      | pool | name |
      | fixed | Darth |
      | fixed | Luke |
      | fixed | Leia |
      | fork-join | Darth |
      | fork-join | Luke |
      | fork-join | Leia |

  Scenario Outline: a message sent to RabbitMQ is only received by the listeners of the scenario (<routing key>, <name>)
    When we put on "/parallel/messages/<routing key>":
      """
      <name>
      """
    Then within 10000ms calling "/parallel/state/bean" returns "<name>"
    And during 200ms calling "/parallel/state/bean" returns "<name>"

    Examples:
      | routing key | name |
      | simple | Darth |
      | simple | Luke |
      | simple | Leia |
      | simple | Han |
      | direct | Darth |
      | direct | Luke |
      | direct | Leia |
      | direct | Han |
      | rejected | Darth |
      | rejected | Luke |
      | rejected | Leia |
      | rejected | Han |
      | queue | Darth |
      | queue | Luke |
      | queue | Leia |
      | queue | Han |

  Scenario Outline: a listener of RabbitMQ started by a scenario only receives its messages (<type>, <name>)
    When we put on "/parallel/listeners/<type>/<greeting>":
      """
      <name>
      """
    Then calling "/parallel/state/bean" returns "<greeting> <name>"

    Examples:
      | type | name | greeting |
      | simple | Darth | Hello |
      | simple | Luke | Hi |
      | simple | Leia | Hey |
      | simple | Han | Bonjour |
      | simple | Rey | Hola |
      | simple | Finn | Ciao |
      | direct | Darth | Hello |
      | direct | Luke | Hi |
      | direct | Leia | Hey |
      | direct | Han | Bonjour |
      | direct | Rey | Hola |
      | direct | Finn | Ciao |

  Scenario Outline: the state kept in <store> is the one of the scenario (<name>)
    When we put on "/parallel/state/<store>":
      """
      <name>
      """
    Then during 200ms calling "/parallel/state/<store>" returns "<name>"

    Examples:
      | store | name |
      | redis | Darth |
      | redis | Luke |
      | redis | Leia |
      | redis | Han |
      | unmanaged-redis | Darth |
      | unmanaged-redis | Luke |
      | unmanaged-redis | Leia |
      | unmanaged-redis | Han |
      | bean | Darth |
      | bean | Luke |
      | bean | Leia |
      | bean | Han |
      | stack | Darth |
      | stack | Luke |
      | stack | Leia |
      | stack | Han |
      | bean-and-its-reader | Darth |
      | bean-and-its-reader | Luke |
      | bean-and-its-reader | Leia |
      | bean-and-its-reader | Han |

  Scenario Outline: the stubs and the invocations of a Mockito bean are the ones of the scenario (<greeter>, <name>)
    Then calling "/parallel/greeter/stubbedGreeter/Vader" returns "stubbed at startup"
    Given the <greeter> greets "Vader" with "I am your father, <name>"
    Then during 200ms calling "/parallel/greeter/<greeter>/Vader" returns "I am your father, <name>"
    When we call "/parallel/greeter/<greeter>/<name>"
    Then the <greeter> has greeted "<name>" once
    When the <greeter> is reset
    Then the <greeter> has never greeted "<name>"
    And calling "/parallel/greeter/spiedGreeter/Vader" returns "Hello Vader"

    Examples:
      | greeter | name |
      | spiedGreeter | Luke |
      | spiedGreeter | Leia |
      | spiedGreeter | Han |
      | spiedGreeter | Rey |
      | mockedGreeter | Luke |
      | mockedGreeter | Leia |
      | mockedGreeter | Han |
      | mockedGreeter | Rey |

  Scenario Outline: the mocks reset by Spring forget the previous scenario of the lane (<attempt>)
    When we call "/parallel/greeter/resetGreeter/Vader"
    Then the resetGreeter has greeted "Vader" once

    Examples:
      | attempt |
      | 1 |
      | 2 |
      | 3 |
      | 4 |
      | 5 |
      | 6 |
      | 7 |
      | 8 |
      | 9 |
      | 10 |

  Scenario Outline: the lane follows the Reactor threads (<name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    Then calling "/parallel/reactor" returns "Hello <name>"

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: the scheduled methods are executed for each scenario (<name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    Then within 5000ms calling "/parallel/periodically/scheduled" returns "Hello <name>"

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: the Quartz jobs are executed by the scheduler of the scenario (<name>)
    Given that calling "http://backend/greeting" will return "Hello <name>"
    # the previous scenario of the lane might have paused it
    When we put on "/parallel/quartz/start":
      """
      """
    Then within 5000ms calling "/parallel/periodically/quartz" returns "Hello <name>"
    # which has no effect on the scheduler of the others
    When we put on "/parallel/quartz/pause":
      """
      """

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |

  Scenario: the thread pool is not shut down while other scenarios are running
    Given the thread pool executor is cleaned between test runs
    When we start an infinite task
    Then during 500ms it is not true that infinite task has been shutdown

  Scenario: the server is the one expected by the execution of the pom.xml
    Then calling "/parallel/server" returns "{{{_properties.expectedServer}}}"

  Scenario Outline: clearing the caches clears the ones of the scenario (<name>)
    Given that the cache nameOfTheCache will contain:
      """
      name: <name>
      """
    And that within 5000ms the cache nameOfTheCache contains:
      """
      name: <name>
      """
    When we clear all the caches
    Then the cache nameOfTheCache contains:
      """
      name: ?isNull
      """

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |

  Scenario Outline: the beans of the scenario still have its lane when they are destroyed, as <name>
    When the beans of the scenario are destroyed in its lane

    Examples:
      | name  |
      | Darth |
      | Luke  |
      | Leia  |
      | Han   |

  Scenario Outline: a bean declared with an interface can be injected with its own class (<name>)
    Then the notebook only contains "<name>" once written

    Examples:
      | name |
      | Darth |
      | Luke |
      | Leia |
      | Han |
      | Rey |
      | Finn |

  Scenario Outline: a bean declared with an abstract class of the JDK too (<day>)
    Then the clock gives the instant "2026-01-0<day>T00:00:00Z" once set

    Examples:
      | day |
      | 1 |
      | 2 |
      | 3 |
      | 4 |
      | 5 |
      | 6 |
