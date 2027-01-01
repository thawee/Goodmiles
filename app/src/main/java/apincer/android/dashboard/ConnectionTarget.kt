package apincer.android.dashboard

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Binds one connection to one car, even if the owner changes the selection during a reply. */
internal data class ConnectionTarget(val source: Source, val car: CarRow?)

internal fun connectionTargets(sources: Flow<Source>, cars: Flow<CarRow?>): Flow<ConnectionTarget> =
    combine(sources, cars, ::ConnectionTarget).distinctUntilChanged { old, new ->
        old.source == new.source && old.car?.id == new.car?.id &&
            old.car?.diagnosticsProfile == new.car?.diagnosticsProfile &&
            old.car?.experimentalSensors == new.car?.experimentalSensors && old.car?.fuel == new.car?.fuel &&
            old.car?.gearbox == new.car?.gearbox
    }
