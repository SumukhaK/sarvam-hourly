package autowakeup.core

enum class ProtectionStatus { PROTECTED, DEGRADED, UNKNOWN, FORCE_STOPPED, UNSUPPORTED }

enum class StandbyBucket { ACTIVE, WORKING_SET, FREQUENT, RARE, RESTRICTED }

enum class WakeSource { ALARM, JOB, BOOT, PUSH, WIDGET, USER }

enum class WakeTrigger { CHECK, BOOT, ALARM, JOB, PUSH, WIDGET, USER }

enum class ForceStopState { NOT_FORCE_STOPPED, FORCE_STOPPED, UNKNOWN }

enum class JobDiagnosis { KNOWN, UNKNOWN }
