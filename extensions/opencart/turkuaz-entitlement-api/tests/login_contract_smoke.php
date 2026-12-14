<?php
// 📄 Dosya Yolu: /extensions/opencart/turkuaz-entitlement-api/tests/login_contract_smoke.php
// 📌 Amac: OpenCart 3.x controller customer service ve entitlement gate contract smoke testi
// 📌 Modul - PHP
// Version: 0.2.1
// Aciklama: Login, token scope, siparis policy, request ve duplicate fixture
// Bagimli Oldugu Katman: Controller | Service | Repo/Model | Tool

class Controller {}

class CustomerServiceStub {
    public $calls = 0;

    public function login($email, $password) {
        $this->calls++;
        return $email === 'test@example.org' && $password === 'test-pass';
    }
}

class CustomerModelStub {
    public function getCustomerByEmail($email) {
        return array('customer_id' => 7, 'email' => $email);
    }
}

class EntitlementModelStub {
    public $active = true;
    public $activated = false;
    public $activationCode = '';

    public function parseProjectMap($raw, $limit) {
        return array(12 => array(
            'project_code' => 'UNIZIP',
            'entitlement_type' => 'SOFTWARE_LICENSE',
            'entitlement_code' => 'UNIZIP_PRO'
        ));
    }

    public function findActiveOrderProduct($customer_id, $store_id, $project, $map, $statuses) {
        return array('order_id' => 30, 'product_id' => 12);
    }

    public function ensureEntitlement($customer_id, $store_id, $order_id, $product_id, $map) {
        return array(
            'entitlement_id' => 42,
            'entitlement_type' => 'SOFTWARE_LICENSE',
            'device_limit' => 1,
            'project_code' => 'UNIZIP',
            'entitlement_code' => 'UNIZIP_PRO'
        );
    }

    public function isEntitlementActive($entitlement) {
        return $this->active;
    }

    public function findDevice($id, $device) {
        return false;
    }

    public function activeDeviceCount($id) {
        return 0;
    }

    public function activateDevice($entitlement, $device, $device_name, $token, $statuses) {
        if ($statuses !== '5') throw new RuntimeException('order policy not forwarded');
        if ($this->activationCode !== '') return array('success' => false, 'code' => $this->activationCode);
        $this->activated = true;
        return array('success' => true, 'entitlement' => $entitlement);
    }
}

class LoaderStub {
    public function model($route) {}
}

class ConfigStub {
    public function get($key) {
        $values = array(
            'module_turkuaz_entitlement_api_status' => true,
            'module_turkuaz_entitlement_api_project_map' => '',
            'module_turkuaz_entitlement_api_default_device_limit' => 1,
            'module_turkuaz_entitlement_api_order_status_ids' => '5',
            'module_turkuaz_entitlement_api_offline_grace_days' => 7,
            'config_store_id' => 1
        );
        return isset($values[$key]) ? $values[$key] : null;
    }
}

class ResponseStub {
    public $body = '';

    public function addHeader($header) {}
    public function setOutput($output) { $this->body = $output; }
}

define('DIR_SYSTEM', dirname(__DIR__) . '/upload/system/');
require_once dirname(__DIR__) . '/upload/catalog/controller/extension/module/turkuaz_entitlement_api.php';

class LicenseControllerFixture extends ControllerExtensionModuleTurkuazEntitlementApi {
    public $rawBody = null;
    protected function readLicenseBody() {
        return $this->rawBody === null ? json_encode($this->request->post) : $this->rawBody;
    }
}

function runLoginCase($active, $activationCode = '') {
    $controller = new LicenseControllerFixture();
    $controller->load = new LoaderStub();
    $controller->customer = new CustomerServiceStub();
    $controller->model_account_customer = new CustomerModelStub();
    $model = new EntitlementModelStub();
    $model->active = $active;
    $model->activationCode = $activationCode;
    $controller->model_extension_module_turkuaz_entitlement_api = $model;
    $controller->config = new ConfigStub();
    $controller->response = new ResponseStub();
    $controller->request = (object) array('post' => array(
        'email' => 'test@example.org',
        'password' => 'test-pass',
        'device_id' => 'smoke-device'
    ), 'server' => array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'application/json'));

    $controller->login();
    $result = json_decode($controller->response->body, true);
    if ($controller->customer->calls !== 1) {
        throw new RuntimeException('OpenCart customer service not invoked');
    }
    if ($activationCode !== '') {
        if ($result['success'] || $result['code'] !== $activationCode || isset($result['token']) || $model->activated) {
            throw new RuntimeException('Failed activation returned a token');
        }
    } elseif ($active) {
        if (!$result['success'] || !$model->activated || !preg_match('/^[a-f0-9]{64}$/D', $result['token'])
            || !preg_match('/^[a-f0-9]{64}$/D', $result['refresh_token']) || $result['token'] === $result['refresh_token']) {
            throw new RuntimeException('Valid customer login failed');
        }
    } else {
        if ($result['success'] || $result['code'] !== 'entitlement_inactive'
            || $model->activated) {
            throw new RuntimeException('Expired entitlement was activated');
        }
    }
}

runLoginCase(true);
runLoginCase(false);
runLoginCase(true, 'device_limit');
runLoginCase(true, 'entitlement_inactive');
runLoginCase(true, 'activation_failed');
echo "OpenCart entitlement login smoke PASS\n";

// SQL ordering fixture; real DB concurrency remains an integration gate.
define('DB_PREFIX', 'fixture_');
class Model { public $db; }
require_once dirname(__DIR__) . '/upload/catalog/model/extension/module/turkuaz_entitlement_api.php';
class ActivationDbStub {
    public $locked = false;
    public $active = true;
    public $eligibleOrder = true;
    public $device = false;
    public $duplicateDevice = false;
    public $count = 0;
    public $writes = 0;
    public $failWrite = false;
    public function escape($s) { return addslashes($s); }
    public function getLastId() { return 99; }
    public function query($sql) {
        if (strpos($sql, 'LOCK TABLES ') === 0) {
            assertOrderLocks($sql);
            $this->locked = true; return;
        }
        if ($sql === 'UNLOCK TABLES') { $this->locked = false; return; }
        if (!$this->locked) throw new RuntimeException('query outside lock');
        if (strpos($sql, 'SELECT * FROM `fixture_turkuaz_entitlement`') === 0) {
            return $this->result($this->active ? array('entitlement_id' => 42, 'device_limit' => 1,
                'customer_id' => 7, 'project_code' => 'UNIZIP', 'store_id' => 7, 'order_id' => 30, 'product_id' => 12) : false);
        }
        if (strpos($sql, 'SELECT o.order_id') === 0) {
            assertOrderScope($sql);
            return $this->result($this->eligibleOrder ? array('order_id' => 30) : false);
        }
        if (strpos($sql, 'SELECT * FROM `fixture_turkuaz_entitlement_device`') === 0) {
            if (strpos($sql, 'LIMIT 2') === false) throw new RuntimeException('device ambiguity not checked');
            if ($this->duplicateDevice) return (object) array('num_rows' => 2);
            return $this->result($this->device);
        }
        if (strpos($sql, 'SELECT COUNT(*)') === 0) return $this->result(array('total' => $this->count));
        if (strpos($sql, 'INSERT INTO ') === 0 || strpos($sql, 'UPDATE ') === 0) {
            if ($this->failWrite) throw new RuntimeException('fixture write failure');
            $this->writes++;
            return;
        }
        throw new RuntimeException('unexpected query');
    }
    private function result($row) { return (object) array('num_rows' => $row === false ? 0 : 1, 'row' => $row); }
}
foreach (array(
    array(true, false, 0, 'ok'),
    array(true, false, 1, 'device_limit'),
    array(true, array('entitlement_device_id' => 3, 'status' => 0), 1, 'device_limit'),
    array(true, array('entitlement_device_id' => 3, 'status' => 1), 1, 'ok'),
    array(true, array('entitlement_device_id' => 3, 'status' => 0), 0, 'ok'),
    array(false, false, 0, 'entitlement_inactive')
) as $case) {
    $model = new ModelExtensionModuleTurkuazEntitlementApi();
    $db = new ActivationDbStub();
    list($db->active, $db->device, $db->count, $expected) = $case;
    $model->db = $db;
    $result = $model->activateDevice(array('entitlement_id' => 42), 'fixture-device', 'fixture-name', 'fixture-token', '5');
    if ($db->locked || $result['success'] !== ($expected === 'ok')
        || $db->writes !== ($expected === 'ok' ? 1 : 0)
        || ($expected !== 'ok' && $result['code'] !== $expected)) {
        throw new RuntimeException('Activation SQL contract failed: ' . $expected);
    }
}
$model = new ModelExtensionModuleTurkuazEntitlementApi();
$db = new ActivationDbStub();
$db->failWrite = true;
$model->db = $db;
try {
    $model->activateDevice(array('entitlement_id' => 42), 'fixture-device', 'fixture-name', 'fixture-token', '5');
    throw new LogicException('expected write failure');
} catch (RuntimeException $failure) {
    if ($failure->getMessage() !== 'fixture write failure' || $db->locked) throw $failure;
}
echo "OpenCart activation SQL contract smoke PASS\n";

// Token scope and serialized validation SQL contract; no live DB claim.
class TokenDbStub {
    public $locked = false;
    public $rows = 1;
    public $identityRows = 1;
    public $eligibleOrder = true;
    public $touches = 0;
    public $failTouch = false;
    public $logoutSql = '';
    public function escape($value) { return addslashes($value); }
    public function query($sql) {
        if (strpos($sql, 'LOCK TABLES ') === 0) {
            if (strpos($sql, ' AS d WRITE') === false || strpos($sql, ' AS e READ') === false)
                throw new RuntimeException('incorrect alias lock');
            assertOrderLocks($sql);
            $this->locked = true;
            return;
        }
        if ($sql === 'UNLOCK TABLES') { $this->locked = false; return; }
        if (strpos($sql, 'SELECT d.*') === 0) {
            if (!$this->locked) throw new RuntimeException('unlocked validation');
            $this->assertScope($sql);
            return (object) array('num_rows' => $this->rows, 'row' => array('entitlement_device_id' => 9, 'entitlement_id' => 42, 'customer_id' => 7,
                'store_id' => 7, 'order_id' => 30, 'product_id' => 12));
        }
        if (strpos($sql, 'SELECT o.order_id') === 0) {
            if (!$this->locked) throw new RuntimeException('unlocked order check');
            assertOrderScope($sql);
            return (object) array('num_rows' => $this->eligibleOrder ? 1 : 0);
        }
        if (strpos($sql, 'SELECT d.entitlement_device_id') === 0) {
            if (!$this->locked || strpos($sql, "d.entitlement_id = '42'") === false
                || strpos($sql, "d.device_id = 'fixture-device'") === false || strpos($sql, 'LIMIT 2') === false)
                throw new RuntimeException('missing identity scope');
            return (object) array('num_rows' => $this->identityRows);
        }
        if (strpos($sql, 'SET last_seen_at') !== false) {
            if (!$this->locked || strpos($sql, hash('sha256', 'fixture-token')) === false)
                throw new RuntimeException('unscoped touch');
            if ($this->failTouch) throw new RuntimeException('fixture touch failure');
            $this->touches++;
            return;
        }
        if (strpos($sql, "SET d.status = '0'") !== false) {
            $this->assertScope($sql);
            $this->logoutSql = $sql;
            return;
        }
        throw new RuntimeException('unexpected token query');
    }
    private function assertScope($sql) {
        foreach (array("d.token_hash = '" . hash('sha256', 'fixture-token') . "'",
            "d.device_id = 'fixture-device'", "d.project_code = 'UNIZIP'", "e.project_code = d.project_code",
            "e.customer_id = d.customer_id", "e.store_id = '7'", "e.entitlement_type = 'SOFTWARE_LICENSE'") as $required) {
            if (strpos($sql, $required) === false) throw new RuntimeException('missing token scope');
        }
    }
}
foreach (array(0, 1, 2) as $rows) {
    $model = new ModelExtensionModuleTurkuazEntitlementApi();
    $db = new TokenDbStub();
    $db->rows = $rows;
    $model->db = $db;
    $result = $model->validateToken('fixture-token', 'fixture-device', 'UNIZIP', 7, '5');
    if (($result !== false) !== ($rows === 1) || $db->locked || $db->touches !== ($rows === 1 ? 1 : 0))
        throw new RuntimeException('token validation contract failed');
    $model->deactivateToken('fixture-token', 'fixture-device', 'UNIZIP', 7);
    if ($db->logoutSql === '') throw new RuntimeException('logout missing');
}
$model = new ModelExtensionModuleTurkuazEntitlementApi();
$db = new TokenDbStub();
$db->failTouch = true;
$model->db = $db;
try {
    $model->validateToken('fixture-token', 'fixture-device', 'UNIZIP', 7, '5');
    throw new LogicException('expected touch failure');
} catch (RuntimeException $failure) {
    if ($failure->getMessage() !== 'fixture touch failure' || $db->locked) throw $failure;
}
echo "OpenCart token scope SQL contract smoke PASS\n";

function assertOrderLocks($sql) {
    foreach (array('`fixture_order` AS o READ', '`fixture_order_product` AS op READ') as $required) {
        if (strpos($sql, $required) === false) throw new RuntimeException('missing order lock');
    }
}

function assertOrderScope($sql) {
    foreach (array("o.order_id = '30'", "o.customer_id = '7'", "o.store_id = '7'",
        "op.product_id = '12'", 'op.quantity > 0', 'o.order_status_id IN (5)') as $required) {
        if (strpos($sql, $required) === false) throw new RuntimeException('missing order scope');
    }
}

$model = new ModelExtensionModuleTurkuazEntitlementApi();
$db = new ActivationDbStub();
$db->eligibleOrder = false;
$model->db = $db;
$result = $model->activateDevice(array('entitlement_id' => 42), 'fixture-device', 'fixture-name', 'fixture-token', '5');
if ($result['success'] || $result['code'] !== 'entitlement_inactive' || $db->writes || $db->locked)
    throw new RuntimeException('ineligible order activated');
$result = $model->activateDevice(array('entitlement_id' => 42), 'fixture-device', 'fixture-name', 'fixture-token', '');
if ($result['success'] || $db->writes || $db->locked) throw new RuntimeException('empty order policy accepted');

$db = new TokenDbStub();
$db->eligibleOrder = false;
$model->db = $db;
if ($model->validateToken('fixture-token', 'fixture-device', 'UNIZIP', 7, '5') !== false || $db->touches || $db->locked)
    throw new RuntimeException('ineligible order validated');
if ($model->validateToken('fixture-token', 'fixture-device', 'UNIZIP', 7, '') !== false || $db->touches || $db->locked)
    throw new RuntimeException('empty validation policy accepted');
// Logout must remain available after order revocation.
$model->deactivateToken('fixture-token', 'fixture-device', 'UNIZIP', 7);
if ($db->logoutSql === '') throw new RuntimeException('revoked order logout blocked');
echo "OpenCart order eligibility SQL contract smoke PASS\n";

// Ambiguous legacy devices must not be selected or overwritten.
$model = new ModelExtensionModuleTurkuazEntitlementApi();
$db = new ActivationDbStub();
$db->duplicateDevice = true;
$model->db = $db;
try {
    $model->activateDevice(array('entitlement_id' => 42), 'fixture-device', 'fixture-name', 'fixture-token', '5');
    throw new LogicException('expected duplicate denial');
} catch (RuntimeException $failure) {
    if ($failure->getMessage() !== 'Ambiguous device record' || $db->locked || $db->writes) throw $failure;
}
$db = new TokenDbStub();
$db->identityRows = 2;
$model->db = $db;
if ($model->validateToken('fixture-token', 'fixture-device', 'UNIZIP', 7, '5') !== false || $db->touches || $db->locked)
    throw new RuntimeException('duplicate device validated');

foreach (array(
    array('email' => array('bad')),
    array('password' => 123),
    array('device_id' => str_repeat('x', 129)),
    array('device_name' => "bad\nname"),
    array('project_code' => null),
    array('token' => array('bad')),
    array('app_version' => str_repeat('x', 65))
) as $badInput) {
    foreach (array('login', 'validate', 'logout') as $action) {
        $controller = new LicenseControllerFixture();
        $controller->load = new LoaderStub();
        $controller->customer = new CustomerServiceStub();
        $controller->config = new ConfigStub();
        $controller->response = new ResponseStub();
        $controller->request = (object) array('post' => array_merge(array(
            'email' => 'test@example.org', 'password' => 'test-pass',
            'device_id' => 'fixture-device', 'token' => 'fixture-token'
        ), $badInput), 'server' => array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'application/json'));
        // No model is supplied: malformed input must fail before any model operation.
        $controller->$action();
        $result = json_decode($controller->response->body, true);
        if ($result['success'] || $result['code'] !== 'invalid_input' || $controller->customer->calls !== 0)
            throw new RuntimeException('invalid request accepted');
    }
}
echo "OpenCart duplicate device and request validation smoke PASS\n";

// Raw HTTP body contract: malformed data must never fall through to populated POST.
$headers = array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'application/json; charset=UTF-8');
$valid = json_encode(array('email' => 'test@example.org', 'password' => 'p"ass', 'device_id' => 'd', 'project_code' => 'UNIZIP'));
$decoded = TurkuazEntitlementLicenseRequest::decode($valid, $headers);
if (!is_array($decoded) || $decoded['device_id'] !== 'd') throw new RuntimeException('valid JSON denied');
$escaped = TurkuazEntitlementLicenseRequest::decode('{"\u0074oken":"a","device_id":"d"}', $headers);
if ($escaped['token'] !== 'a') throw new RuntimeException('escaped key denied');
foreach (array(
    '{"token":"a","token":"b"}',
    '{"token":"a","\u0074oken":"b"}',
    '{"token":"a",}',
    '{"token":"a"}{}',
    '{"token":{"token":"a"}}',
    '{"token":true}',
    '{"token":"\uD800"}',
    '[]', 'null', '', '{"token":"a"',
    '{"token":"a"}' . str_repeat(' ', TurkuazEntitlementLicenseRequest::MAX_BODY_BYTES)
) as $badBody) {
    if (TurkuazEntitlementLicenseRequest::decode($badBody, $headers) !== null)
        throw new RuntimeException('invalid JSON body accepted');
    $controller = new LicenseControllerFixture();
    $controller->load = new LoaderStub();
    $controller->customer = new CustomerServiceStub();
    $controller->config = new ConfigStub();
    $controller->response = new ResponseStub();
    $controller->rawBody = $badBody;
    $controller->request = (object) array('post' => array('email' => 'test@example.org',
        'password' => 'test-pass', 'device_id' => 'fixture-device'), 'server' => $headers);
    $controller->login();
    $result = json_decode($controller->response->body, true);
    if ($result['success'] || $result['code'] !== 'invalid_input' || $controller->customer->calls !== 0)
        throw new RuntimeException('malformed body reached authentication');
}
$form = array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'application/x-www-form-urlencoded');
$decoded = TurkuazEntitlementLicenseRequest::decode('password=a%2Bb+z&device_id=d', $form);
if ($decoded['password'] !== 'a+b z') throw new RuntimeException('valid form denied');
foreach (array('token=a&%74oken=b', 'token=a&token=b', 'token%5B%5D=a', 'token=%GG', 'token') as $badForm) {
    if (TurkuazEntitlementLicenseRequest::decode($badForm, $form) !== null)
        throw new RuntimeException('ambiguous form accepted');
}
foreach (array(
    array('REQUEST_METHOD' => 'GET', 'CONTENT_TYPE' => 'application/json'),
    array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'text/plain'),
    array('REQUEST_METHOD' => 'POST', 'CONTENT_TYPE' => 'application/json', 'CONTENT_LENGTH' => '1')
) as $badHeaders) {
    if (TurkuazEntitlementLicenseRequest::decode($valid, $badHeaders) !== null)
        throw new RuntimeException('invalid HTTP envelope accepted');
}
echo "OpenCart bounded HTTP request smoke PASS\n";
