"""Production setup entry points; optional read-only startup diagnostics."""
import os
from guardian.production_http import reply


def _entry(service):
    enabled = os.environ.get('VOID_PROD_ENABLED', 'false')
    if enabled not in ('true', 'false'):
        raise RuntimeError('Invalid production enablement switch')
    preflight = os.environ.get('VOID_PROD_PREFLIGHT_ENABLED', 'false')
    if preflight not in ('true', 'false') or (enabled == 'true' and preflight == 'true'):
        raise RuntimeError('Invalid production preflight switch')
    if preflight == 'true':
        from guardian.production_preflight import run
        run(service, os.environ)
    active = None
    if enabled == 'true':
        from guardian.production_factory import create_account_app, create_business_app
        active = (create_account_app if service == 'account' else create_business_app)()

    def app(env, start):
        path = env.get('PATH_INFO')
        if path == '/livez' and not env.get('QUERY_STRING'):
            if env.get('REQUEST_METHOD') != 'GET':
                return reply(start, '405 Method Not Allowed', {'error':'method_not_allowed'})
            # Process liveness only; not a release or database readiness signal.
            return reply(start, '200 OK', {'status':'alive'})
        if active is not None:
            return active(env, start)
        if path == '/healthz' and not env.get('QUERY_STRING'):
            if env.get('REQUEST_METHOD') != 'GET':
                return reply(start, '405 Method Not Allowed', {'error':'method_not_allowed'})
            return reply(start, '503 Service Unavailable', {'status':'configuration_required'})
        return reply(start, '404 Not Found', {'error':'not_found'})
    return app


def create_account_entry():
    return _entry('account')


def create_business_entry():
    return _entry('business')
