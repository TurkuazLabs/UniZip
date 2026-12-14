<?php
// Dosya Yolu: REPO_ROOT/extensions/opencart/turkuaz-entitlement-api/upload/system/library/turkuaz_entitlement/license_request.php
// Amac: Lisans HTTP body siniri ve tekil string alan sozlesmesi
// Modul - PHP
// Version: 0.2.1
// Aciklama: JSON ve form body icin fail-closed, duplicate-safe decoder
// Bagimli Oldugu Katman: Tool
final class TurkuazEntitlementLicenseRequest {
    const MAX_BODY_BYTES = 16384;

    public static function decode($body, $server) {
        if (!is_string($body) || strlen($body) > self::MAX_BODY_BYTES
            || !is_array($server) || ($server['REQUEST_METHOD'] ?? '') !== 'POST') return null;
        if (isset($server['CONTENT_LENGTH'])) {
            $length = (string)$server['CONTENT_LENGTH'];
            if (!preg_match('/^[0-9]{1,10}$/D', $length) || (int)$length !== strlen($body)) return null;
        }
        $type = $server['CONTENT_TYPE'] ?? '';
        if (!is_string($type)) return null;
        $type = strtolower(trim(explode(';', $type, 2)[0]));
        if ($type === 'application/json') return self::decodeJson($body);
        if ($type === 'application/x-www-form-urlencoded') return self::decodeForm($body);
        return null;
    }

    // This contract is a flat JSON object of strings, not a general-purpose JSON parser.
    // Decode each complete quoted token with PHP's native JSON decoder. Track decoded
    // keys before insertion so escaped aliases cannot silently overwrite earlier fields.
    private static function decodeJson($body) {
        $offset = 0;
        $fields = array();
        self::whitespace($body, $offset);
        if (!self::consume($body, $offset, '{')) return null;
        self::whitespace($body, $offset);
        if (self::consume($body, $offset, '}')) {
            self::whitespace($body, $offset);
            return $offset === strlen($body) ? $fields : null;
        }
        while ($offset < strlen($body)) {
            $key = self::quoted($body, $offset);
            if (!self::validKey($key) || array_key_exists($key, $fields)) return null;
            self::whitespace($body, $offset);
            if (!self::consume($body, $offset, ':')) return null;
            self::whitespace($body, $offset);
            $value = self::quoted($body, $offset);
            if ($value === null) return null;
            $fields[$key] = $value;
            self::whitespace($body, $offset);
            if (self::consume($body, $offset, '}')) {
                self::whitespace($body, $offset);
                return $offset === strlen($body) ? $fields : null;
            }
            if (!self::consume($body, $offset, ',')) return null;
            self::whitespace($body, $offset);
        }
        return null;
    }

    private static function quoted($body, &$offset) {
        $start = $offset;
        if (!self::consume($body, $offset, '"')) return null;
        $length = strlen($body);
        while ($offset < $length) {
            $char = $body[$offset++];
            if ($char === '\\') {
                if ($offset >= $length) return null;
                $offset++;
            } elseif ($char === '"') {
                $value = json_decode(substr($body, $start, $offset - $start));
                return json_last_error() === JSON_ERROR_NONE && is_string($value) ? $value : null;
            }
        }
        return null;
    }

    private static function consume($body, &$offset, $expected) {
        if ($offset >= strlen($body) || $body[$offset] !== $expected) return false;
        $offset++;
        return true;
    }

    private static function whitespace($body, &$offset) {
        $length = strlen($body);
        while ($offset < $length && strpos(" \t\r\n", $body[$offset]) !== false) $offset++;
    }

    private static function validKey($key) {
        return is_string($key) && preg_match('/^[A-Za-z_][A-Za-z0-9_]{0,63}$/D', $key) === 1;
    }

    private static function decodeForm($body) {
        $fields = array();
        if ($body === '') return $fields;
        foreach (explode('&', $body) as $pair) {
            $parts = explode('=', $pair, 2);
            if (count($parts) !== 2 || preg_match('/%(?![0-9a-fA-F]{2})/', $pair)) return null;
            $key = urldecode($parts[0]);
            $value = urldecode($parts[1]);
            if (!self::validKey($key) || array_key_exists($key, $fields) || preg_match('//u', $value) !== 1) return null;
            $fields[$key] = $value;
        }
        return $fields;
    }
}
