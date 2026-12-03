"""Native-only production HTTP boundary; no service or secret provisioning."""
import json


def reply(start, status, value):
    body = json.dumps(value, separators=(',', ':'), ensure_ascii=True).encode('ascii')
    start(status, [('Content-Type', 'application/json'), ('Cache-Control', 'no-store'),
                   ('X-Content-Type-Options', 'nosniff'), ('Content-Length', str(len(body)))])
    return [body]


def wrap(service, api, *, readiness, authorize=None, downloads=None):
    if service not in ('account', 'business') or not callable(api) or not callable(readiness):
        raise ValueError('Invalid production HTTP configuration')
    if service == 'account' and not callable(authorize):
        raise ValueError('Account authorization required')
    if service == 'business' and (authorize is not None or downloads is not None):
        raise ValueError('Business route separation required')

    def application(env, start):
        path = env.get('PATH_INFO', '')
        if env.get('HTTP_ORIGIN') or env.get('HTTP_COOKIE'):
            return reply(start, '403 Forbidden', {'error': 'access_denied'})
        if env.get('QUERY_STRING'):
            return reply(start, '404 Not Found', {'error': 'not_found'})
        if path == '/healthz':
            if env.get('REQUEST_METHOD') != 'GET':
                return reply(start, '405 Method Not Allowed', {'error': 'method_not_allowed'})
            try:
                if readiness() is not True:
                    raise RuntimeError('unavailable')
            except Exception:
                return reply(start, '503 Service Unavailable', {'status': 'unavailable'})
            return reply(start, '200 OK', {'status': 'ready', 'mode': 'production-' + service})
        if service == 'account':
            if path in ('/v2/challenge', '/v2/execute'):
                if env.get('REQUEST_METHOD') != 'POST':
                    return reply(start, '405 Method Not Allowed', {'error': 'method_not_allowed'})
                try:
                    denied = authorize(env)
                except Exception:
                    return reply(start, '503 Service Unavailable', {'error': 'unavailable'})
                if denied is not None:
                    return reply(start, *denied)
                return api(env, start)
            if downloads is not None and path.startswith('/v2/releases/'):
                return downloads(env, start)
        elif path.startswith('/owner/v2/') and path not in ('/owner/v2/price', '/owner/v2/issue'):
            # No legacy price changes or free-invitation issuance in public variant.
            return api(env, start)
        return reply(start, '404 Not Found', {'error': 'not_found'})
    return application
