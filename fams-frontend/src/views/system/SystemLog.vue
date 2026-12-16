<template>
  <div class="page-container">
    <div class="page-header" style="display:flex;justify-content:space-between;align-items:center">
      <h2>操作日志</h2>
      <span style="color:var(--t-sub);font-size:13px">共 {{ total }} 条</span>
    </div>
    <el-table v-if="!appStore.isPhone" :data="pagedLogs" border stripe size="small" class="fill">
      <el-table-column prop="time" label="时间" width="180" />
      <el-table-column prop="user" label="操作人" width="140" />
      <el-table-column prop="org" label="组织" width="120" />
      <el-table-column prop="module" label="模块" min-width="140" />
      <el-table-column prop="action" label="操作内容" min-width="160" show-overflow-tooltip />
      <el-table-column prop="detail" label="明细" min-width="200" show-overflow-tooltip />
      <el-table-column prop="result" label="结果" width="80">
        <template #default="{ row }">
          <el-tag :type="row.result === '成功' ? 'success' : 'danger'" size="small">{{ row.result }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="ip" label="IP" width="140" />
    </el-table>
    <MobileRecordList v-else :columns="mobileColumns" :rows="pagedLogs" empty-text="暂无操作日志" />
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="pageSize"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        background
        small
        @current-change="load"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { dataService, COLLECTION } from '../../services'
import { useAppStore } from '../../store/app'
import MobileRecordList from '../../components/mobile/MobileRecordList.vue'

const appStore = useAppStore()

/** 手机卡片列：字段与状态色口径与桌面表格保持一致 */
const mobileColumns = [
  { prop: 'action', label: '操作内容', primary: true },
  { prop: 'time', label: '时间' },
  { prop: 'user', label: '操作人' },
  { prop: 'org', label: '组织' },
  { prop: 'module', label: '模块' },
  { prop: 'detail', label: '明细' },
  { prop: 'result', label: '结果', type: 'tag', tagType: row => (row.result === '成功' ? 'success' : 'danger') },
  { prop: 'ip', label: 'IP' }
]

const page = ref(1)
const pageSize = ref(20)
const total = ref(0)
const logs = ref([])

// 服务端分页 + 按 time 倒序：operation-logs 是 append-only 大表（数是万级），
// 不能靠不分页 list 的 2000 条上限；最近记录必须出现在第 1 页。
async function load() {
  try {
    const res = await dataService.page(COLLECTION.operationLogs, {
      page: page.value,
      pageSize: pageSize.value,
      sortBy: 'time',
      sortOrder: 'desc'
    })
    logs.value = res?.rows || []
    total.value = Number(res?.total) || 0
  } catch (e) {
    logs.value = []
    total.value = 0
    console.warn('[operation-logs] 分页加载失败：', e?.message || e)
  }
}
function onSizeChange() {
  page.value = 1
  load()
}
onMounted(load)

/** 后端切面写 SUCCESS/FAILED（老种子数据是中文），统一成中文展示，标签色才正确 */
const resultText = v => (v === 'SUCCESS' ? '成功' : v === 'FAILED' ? '失败' : v)

const pagedLogs = computed(() => logs.value.map(r => ({
  time: r.time,
  user: r.operator,
  org: r.operatorOrg,
  module: r.module,
  action: r.action,
  detail: r.detail,
  result: resultText(r.result),
  ip: r.ip
})))
</script>

<style scoped>
.pager {
  display: flex;
  justify-content: flex-end;
}
</style>
