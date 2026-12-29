import { useId } from 'react'
import { ChevronDown } from 'lucide-react'

export interface FilterOption {
  value: string
  label: string
}

export function FilterSelect({
  label,
  value,
  options,
  onChange,
}: {
  label: string
  value: string
  options: FilterOption[]
  onChange: (value: string) => void
}) {
  const id = useId()
  return (
    <div className="filter-control">
      <label className="filter-label" htmlFor={id}>{label}</label>
      <div className="select-field">
        <select id={id} value={value} onChange={(event) => onChange(event.target.value)}>
          {options.map((option) => (
            <option key={option.value} value={option.value}>{option.label}</option>
          ))}
        </select>
        <ChevronDown size={14} aria-hidden="true" />
      </div>
    </div>
  )
}
