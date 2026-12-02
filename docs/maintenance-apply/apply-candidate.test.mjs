import test from "node:test";
import assert from "node:assert/strict";
import {plan,parseResult,apply} from "./apply-candidate.mjs";
const cases=[
  [
    "valid",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    200
  ],
  [
    "disabled",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "false",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "no header",
    {
      "method": "POST",
      "path": "/apply",
      "header": "",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    404
  ],
  [
    "wrong path",
    {
      "method": "POST",
      "path": "/preview",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    404
  ],
  [
    "wrong method",
    {
      "method": "GET",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    404
  ],
  [
    "wrong branch",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "wrong",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "wrong trigger",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "wrong",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "wrong invocation",
    {
      "method": "POST",
      "path": "/apply",
      "header": "wrong",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "wrong event type",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "storage_object_created",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "wrong name",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "wrong"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "future",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796266500000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "stale",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796268900000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    204
  ],
  [
    "boundary",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796268600000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    200
  ],
  [
    "wrong minute",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:01:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "invalid date",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-02-30T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    403
  ],
  [
    "wrong host",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "example.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "wrong role",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_owner",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "wrong db",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_apply_qa",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "no password",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": false,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "extra options",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode",
        "options"
      ]
    },
    503
  ],
  [
    "no tls",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {
      "VOID_MAINTENANCE_APPLY_ENABLED": "true",
      "NEON_BRANCH_ID": "br-crimson-resonance-biipjrjf",
      "VOID_APPLY_TRIGGER_ID": "trigger-example"
    },
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "disable",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ],
  [
    "missing config",
    {
      "method": "POST",
      "path": "/apply",
      "header": "test",
      "event": {
        "version": 1,
        "invocation_id": "test",
        "trigger": {
          "id": "trigger-example",
          "type": "schedule",
          "name": "void-guardian-stage-maintenance-apply"
        },
        "data": {
          "scheduled_at": "2026-12-03T03:00:00Z"
        }
      }
    },
    {},
    1796267100000,
    {
      "protocol": "postgresql:",
      "hostname": "ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech",
      "port": "",
      "username": "guardian_v2_stage_apply",
      "hasPassword": true,
      "pathname": "/void_guardian_v2_stage",
      "hash": "",
      "sslmode": "require",
      "queryKeys": [
        "sslmode"
      ]
    },
    503
  ]
];
for(const [n,i,e,t,u,expected] of cases)test(n,()=>assert.equal(plan(i,e,t,u).status,expected));
const resultCases=[
  [
    "apply",
    {
      "mode": "apply",
      "unused_single": 10,
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0
    },
    true
  ],
  [
    "duplicate",
    {
      "mode": "duplicate",
      "original": {
        "mode": "apply",
        "unused_single": 10,
        "unused_collective": 0,
        "consumed_single": 1,
        "consumed_collective": 0
      }
    },
    true
  ],
  [
    "negative",
    {
      "mode": "apply",
      "unused_single": -1,
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0
    },
    false
  ],
  [
    "over cap",
    {
      "mode": "apply",
      "unused_single": 11,
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0
    },
    false
  ],
  [
    "string",
    {
      "mode": "apply",
      "unused_single": "1",
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0
    },
    false
  ],
  [
    "extra",
    {
      "mode": "apply",
      "unused_single": 10,
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0,
      "extra": 1
    },
    false
  ],
  [
    "preview",
    {
      "mode": "preview",
      "unused_single": 10,
      "unused_collective": 0,
      "consumed_single": 1,
      "consumed_collective": 0
    },
    false
  ],
  [
    "nested invalid",
    {
      "mode": "duplicate",
      "original": {
        "mode": "apply",
        "unused_single": 11,
        "unused_collective": 0,
        "consumed_single": 1,
        "consumed_collective": 0
      }
    },
    false
  ],
  [
    "null",
    null,
    false
  ]
];
const body=x=>({results:[{},{},{rows:[[JSON.stringify(x)]]}]});
for(const [n,x,expected] of resultCases)test("result "+n,()=>{if(expected)assert.deepEqual(parseResult(body(x)),x);else assert.throws(()=>parseResult(body(x)));});
test("HTTP wrapper uses one fixed parameterized batch and no redirects",async()=>{
 const [_,i,e,t,u]=cases[0];
 const url="postgresql://guardian_v2_stage_apply:fake@"+u.hostname+"/void_guardian_v2_stage?sslmode=require";
 const req=new Request("https://example.test/apply",{method:"POST",headers:{"X-Neon-Trigger-Invocation-Id":i.header},body:JSON.stringify(i.event)});
 const logs=[];let calls=0;
 const r=await apply(req,{...e,VOID_APPLY_DATABASE_URL:url},async(host,options)=>{calls++;assert.equal(host,"https://"+u.hostname+"/sql");assert.equal(options.redirect,"error");assert.equal(options.headers["Neon-Batch-Read-Only"],"false");const batch=JSON.parse(options.body);assert.deepEqual(batch.queries[2],{query:"SELECT guardian_maintenance_apply.run_daily($1::timestamptz) AS result",params:["2026-12-03T03:00:00.000Z"]});return Response.json(body(resultCases[0][1]));},{info:s=>logs.push(s),error:s=>logs.push(s)},()=>t);
 assert.equal(r.status,204);assert.equal(calls,1);assert.equal(logs.length,1);assert.ok(!logs[0].includes(url));
});
