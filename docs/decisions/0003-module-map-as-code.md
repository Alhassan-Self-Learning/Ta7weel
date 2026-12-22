# 0003: How the module map is enforced, and three readings of it

`ModuleRules` in `build-logic` holds the blueprint's module map. Each module has a `checkModuleDependencies` task, which `ciCheck` runs. A module that is missing from the map fails too.

The map left three points open. They are read this way:

- `:source:direct` and `:source:open` may use `:source:api`. The map gives them only network and model, but they implement that contract.
- `:testing` may use the core modules and the two contract modules. Any module may use `:testing` from its tests, never from app code.
- `:core:model` is a plain Kotlin module. Every other library is an Android module.

`:feature:intake` may not use `:source:api` yet, because the map does not list it. Stage 4 has to decide that.
